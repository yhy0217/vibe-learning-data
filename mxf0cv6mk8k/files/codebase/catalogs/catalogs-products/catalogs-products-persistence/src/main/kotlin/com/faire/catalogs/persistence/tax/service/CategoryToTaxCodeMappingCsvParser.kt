package com.faire.catalogs.persistence.tax.service

import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.opencsv.CSVParserBuilder
import com.opencsv.exceptions.CsvException

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Parses CSV lines into [CategoryToTaxCodeMappingRow].
 * Fixed format (no header): column A (0) = tt_token (taxonomy type token), column B (1) = taxonomy type name (unused),
 * column C (2) = recommended_avatax_code. Each row is expected to be valid data.
 */
object CategoryToTaxCodeMappingCsvParser {
    private const val COL_TAXONOMY_TYPE_TOKEN = 0
    private const val COL_RECOMMENDED_AVATAX_CODE = 2

    private val csvParser = CSVParserBuilder()
        .withSeparator(',')
        .withQuoteChar('"')
        .build()

    fun parseLine(line: String): CategoryToTaxCodeMappingRow? {
        if (line.isBlank()) return null
        val cols = try {
            csvParser.parseLine(line.trim())?.map { it.trim() } ?: return null
        } catch (e: CsvException) {
            logger.warn("CategoryToTaxCodeMappingCsvParser: failed to parse CSV line: ${e.message}")
            return null
        }
        if (cols.size <= COL_RECOMMENDED_AVATAX_CODE) {
            logger.warn("CategoryToTaxCodeMappingCsvParser: not enough columns (${cols.size}): $line")
            return null
        }
        val taxonomyTokenStr = cols.getOrNull(COL_TAXONOMY_TYPE_TOKEN).orEmpty().trim()
        val codeRaw = cols.getOrNull(COL_RECOMMENDED_AVATAX_CODE).orEmpty().trim()
        val recommendedAvataxCode = extractAvataxCode(codeRaw)
        if (taxonomyTokenStr.isEmpty() || recommendedAvataxCode.isEmpty()) {
            logger.warn("CategoryToTaxCodeMappingCsvParser: missing taxonomy_token or recommended_avatax_code: $line")
            return null
        }
        val taxonomyTypeToken = taxonomyTokenStr.toTokenOrNull<TAXONOMY_TYPE>()
        if (taxonomyTypeToken == null) {
            logger.warn("CategoryToTaxCodeMappingCsvParser: invalid taxonomy_token: $taxonomyTokenStr")
            return null
        }
        return CategoryToTaxCodeMappingRow(
            taxonomyTypeToken = taxonomyTypeToken,
            recommendedAvataxCode = recommendedAvataxCode,
        )
    }

    /** If value is "PC040202 description...", returns "PC040202". */
    private fun extractAvataxCode(value: String): String {
        val trimmed = value.trim()
        val firstSpace = trimmed.indexOf(' ')
        return if (firstSpace > 0) trimmed.substring(0, firstSpace) else trimmed
    }
}
