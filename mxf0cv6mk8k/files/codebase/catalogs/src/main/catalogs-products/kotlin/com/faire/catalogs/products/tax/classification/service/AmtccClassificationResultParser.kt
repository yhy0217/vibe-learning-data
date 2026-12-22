package com.faire.catalogs.products.tax.classification.service

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.opencsv.CSVParserBuilder
import com.opencsv.exceptions.CsvException
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val csvParser = CSVParserBuilder()
    .withSeparator(',')
    .withQuoteChar('"')
    .build()

private val logger = Logger.getLogger(ProductArea.TAXES)

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationResultParser @Inject constructor() {

    fun parseProductOptions(content: String): ParseResult {
        val lines = content.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) {
            return ParseResult(rows = listOf(), malformedRowCount = 0)
        }

        val headerCols = parseLine(lines.first()) ?: return ParseResult(rows = listOf(), malformedRowCount = 0)
        val columnIndex: Map<String, Int> = headerCols
            .mapIndexed { idx, name -> name.trim().lowercase() to idx }
            .toMap()

        val missingRequired = AmtccResultFileSchema.ProductOptions.REQUIRED_COLUMNS
            .filter { it !in columnIndex }
        if (missingRequired.isNotEmpty()) {
            logger.warn(
                "AMTCC parser: required columns missing from header",
                mapOf("missing" to missingRequired),
            )
            return ParseResult(rows = listOf(), malformedRowCount = lines.size - 1)
        }

        val tokenIdx = columnIndex.getValue(AmtccResultFileSchema.ProductOptions.PRODUCT_OPTION_TOKEN)
        val codeIdx = columnIndex.getValue(AmtccResultFileSchema.ProductOptions.RECOMMENDED_AVATAX_CODE)
        val descIdx = columnIndex[AmtccResultFileSchema.ProductOptions.RECOMMENDED_AVATAX_CODE_DESCRIPTION]

        val rows = mutableListOf<AmtccProductOptionResultRow>()
        var malformed = 0
        for (line in lines.drop(1)) {
            val cols = parseLine(line)
            if (cols == null) {
                malformed++
                continue
            }
            val token = cols.getOrNull(tokenIdx)?.trim().orEmpty()
            val code = cols.getOrNull(codeIdx)?.trim().orEmpty()
            if (token.isEmpty() || code.isEmpty()) {
                malformed++
                continue
            }
            rows.add(
                AmtccProductOptionResultRow(
                    productOptionToken = token,
                    recommendedAvataxCode = code,
                    recommendedAvataxCodeDescription = descIdx?.let { cols.getOrNull(it) }?.trim().orEmpty(),
                ),
            )
        }
        return ParseResult(rows = rows, malformedRowCount = malformed)
    }

    private fun parseLine(line: String): List<String>? {
        return try {
            csvParser.parseLine(line.trim())?.toList()
        } catch (e: CsvException) {
            logger.warn("AMTCC parser: failed to parse CSV line", mapOf("error" to e.message.orEmpty()))
            null
        }
    }

    data class ParseResult(
        val rows: List<AmtccProductOptionResultRow>,
        val malformedRowCount: Int,
    )
}
