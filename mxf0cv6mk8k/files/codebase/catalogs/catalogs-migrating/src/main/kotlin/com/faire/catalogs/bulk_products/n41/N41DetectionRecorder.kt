package com.faire.catalogs.bulk_products.n41

import com.faire.catalogs.bulk_products.metrics.N41DetectionMetric
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.mapper.common.MapperError
import com.faire.mapper.input.MapperInputResult

private const val MAX_LOGGED_VALUE_LENGTH = 500
private const val HEADER_CELL_SEPARATOR = ", "

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Records each time both bulk uploaders' classifiers try the N41 template on a file, so the N41 exports the detector
 * misses can be found in Datadog and the detection rules tuned against them. It only observes: recording is
 * best-effort, so a failure here is logged and never changes classification or what the brand sees.
 *
 * [N41DetectionMetric] is the statistic. It is counted before anything else, so a failure while summarizing the file
 * for the log can't drop an attempt from the total.
 *
 * The log line names the brand under the shared brand-token key, so it shows up next to the brand's other logs, and
 * names the document. It also describes the file's first non-blank row, because a miss is usually explained by how
 * that row differs from the header the N41 template expects. On a file that isn't an N41 export that row can be a
 * title or product data, so the line carries only its cell count and the cells that name a column the N41 template
 * reads, never free text from the brand's file. Those cells are bounded and stripped of control characters because
 * they still come from the file. A miss is described only by the stage of the mapper that rejected the file, never
 * by the error message, because mapper messages can wrap exception text taken from the file.
 */
object N41DetectionRecorder {
    /**
     * Records one N41 detection attempt. [missReason] is the error that rejected the file; only its stage is logged,
     * and it is ignored when the file did not parse, because the parse error's stage then explains the miss.
     */
    fun record(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        input: MapperInputResult,
        result: N41DetectionMetric.Result,
        missReason: MapperError? = null,
    ) {
        runCatching {
            recordDetection(brandToken, documentToken, input, result, missReason)
        }.onFailure { failure ->
            logger.warn(
                failure,
                "N41 detection recording failed",
                brandMetadata(brandToken) + CustomLogDetails.metadata("document-token" to documentToken.id),
            )
        }
    }

    private fun recordDetection(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        input: MapperInputResult,
        result: N41DetectionMetric.Result,
        missReason: MapperError?,
    ) {
        N41DetectionMetric.increment(N41DetectionMetric.Labels.RESULT withValue result)
        val errorStage = when (input) {
            is MapperInputResult.Error -> input.error.stage
            is MapperInputResult.Success -> missReason?.stage
        }
        val firstRowCells = firstNonBlankRowCells(input)
        val knownColumnNames = firstRowCells.orEmpty().mapNotNull { cell -> cell.takeIf(::isN41SourceColumnName)?.trim() }
        val metadata = brandMetadata(brandToken) + CustomLogDetails.metadata(
            buildMap {
                put("document-token", documentToken.id)
                put("result", result.name)
                errorStage?.let { put("error-stage", it.name) }
                firstRowCells?.let { put("header-cell-count", it.size) }
                if (knownColumnNames.isNotEmpty()) {
                    put("header-cells", knownColumnNames.joinToString(HEADER_CELL_SEPARATOR).toLoggableValue())
                }
            },
        )
        logger.info("N41 detection result", metadata)
    }

    private fun brandMetadata(brandToken: Token<BRAND>): Map<String, Any> {
        return mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id)
    }

    private fun firstNonBlankRowCells(input: MapperInputResult): List<String>? {
        val sheets = (input as? MapperInputResult.Success)?.sheets ?: return null
        val row = sheets.firstOrNull()?.rows?.firstOrNull { row -> row.cells.any { it.value.isNotBlank() } }
        return row?.cells?.map { it.value }
    }

    private fun String.toLoggableValue(): String {
        val escaped = buildString {
            for (char in this@toLoggableValue) {
                if (char.isISOControl()) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        return escaped.take(MAX_LOGGED_VALUE_LENGTH)
    }
}
