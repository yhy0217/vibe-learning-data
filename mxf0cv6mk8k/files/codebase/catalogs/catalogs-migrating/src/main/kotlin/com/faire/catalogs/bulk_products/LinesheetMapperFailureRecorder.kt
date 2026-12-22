package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.metrics.LinesheetMapperFailureMetric
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType

private const val FAILURE_MESSAGE = "Linesheet mapper failure"
private const val RECORDING_FAILED_MESSAGE = "Failed to record linesheet mapper failure"

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Gives both bulk uploaders the same diagnostics so on-call can distinguish a failed run from one that another
 * delivery already submitted and trace either outcome to the brand and file.
 *
 * Recording the warning and [LinesheetMapperFailureMetric] is best-effort and independent so an observability
 * failure does not prevent the run from leaving Processing or hide the failure from both signals.
 */
object LinesheetMapperFailureRecorder {
    fun record(
        reason: LinesheetMapperFailureMetric.Reason,
        linesheetType: LinesheetConfigType,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>? = null,
        importRunStatus: ImportStatus? = null,
    ) {
        runCatching {
            logger.warn(
                FAILURE_MESSAGE,
                buildMetadata(linesheetType, brandToken, documentToken, importRunToken, importRunStatus, reason),
            )
        }.onFailure { failure -> logger.warn(failure, RECORDING_FAILED_MESSAGE) }
        runCatching {
            LinesheetMapperFailureMetric.increment(
                LinesheetMapperFailureMetric.Labels.REASON withValue reason,
                LinesheetMapperFailureMetric.Labels.LINESHEET_TYPE withValue linesheetType,
            )
        }.onFailure { failure -> logger.warn(failure, RECORDING_FAILED_MESSAGE) }
    }

    fun warnLeftByAnotherDelivery(
        linesheetType: LinesheetConfigType,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        status: ImportStatus,
    ) {
        logger.warn(
            "Import run was left as ${status.name} by another delivery of the mapper job",
            failureMetadata(linesheetType, brandToken, documentToken, importRunToken, status),
        )
    }

    /**
     * Lets a handler's warning be joined to the mapper service's failure even when only the handler knows the run.
     * If metadata cannot be built, the caller can still log its warning.
     */
    fun failureMetadata(
        linesheetType: LinesheetConfigType,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>? = null,
        importRunStatus: ImportStatus? = null,
    ): Map<String, Any> {
        return runCatching { buildMetadata(linesheetType, brandToken, documentToken, importRunToken, importRunStatus) }
            .getOrElse { failure ->
                logger.warn(failure, RECORDING_FAILED_MESSAGE)
                mapOf()
            }
    }

    private fun buildMetadata(
        linesheetType: LinesheetConfigType,
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>?,
        importRunStatus: ImportStatus?,
        reason: LinesheetMapperFailureMetric.Reason? = null,
    ): Map<String, Any> {
        val customDetails = CustomLogDetails.metadata(
            buildMap {
                put("linesheet-type", linesheetType.name)
                put("document-token", documentToken.id)
                importRunToken?.let { put("bulk-product-import-run-token", it.id) }
                importRunStatus?.let { put("bulk-product-import-run-status", it.name) }
                reason?.let { put("reason", it.name) }
            },
        )
        return customDetails + (LogMetadataKeys.BRAND_TOKEN to brandToken.id)
    }
}
