package com.faire.catalogs.persistence.tax.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.opencsv.CSVParserBuilder
import com.opencsv.exceptions.CsvException
import java.io.IOException

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Parses CSV lines into [ProductOptionToTaxCodeMappingRow].
 * Fixed format (no header): column D (3) = product_option_token, column J (9) = recommended_avatax_code.
 * Other columns may exist but are unused. Each row is expected to be valid data.
 */
object ProductOptionToTaxCodeMappingCsvParser {
    private const val COL_PRODUCT_OPTION_TOKEN = 3
    private const val COL_RECOMMENDED_AVATAX_CODE = 9

    private val csvParser = CSVParserBuilder()
        .withSeparator(',')
        .withQuoteChar('"')
        .build()

    fun parseLine(line: String): ProductOptionToTaxCodeMappingRow? {
        if (line.isBlank()) return null
        val cols = try {
            csvParser.parseLine(line.trim())?.map { it.trim() } ?: return null
        } catch (e: CsvException) {
            logger.warn("ProductOptionToTaxCodeMappingCsvParser: failed to parse CSV line: ${e.message}")
            return null
        } catch (e: IOException) {
            logger.warn(
                "ProductOptionToTaxCodeMappingCsvParser: failed to parse CSV line (possibly multi-line quoted field): ${e.message}",
            )
            return null
        }
        if (cols.size <= COL_RECOMMENDED_AVATAX_CODE) {
            logger.warn("ProductOptionToTaxCodeMappingCsvParser: not enough columns (${cols.size}): $line")
            return null
        }
        val productOptionTokenStr = cols.getOrNull(COL_PRODUCT_OPTION_TOKEN).orEmpty().trim()
        val codeRaw = cols.getOrNull(COL_RECOMMENDED_AVATAX_CODE).orEmpty().trim()
        val recommendedAvataxCode = extractAvataxCode(codeRaw)
        if (productOptionTokenStr.isEmpty() || recommendedAvataxCode.isEmpty()) {
            logger.warn(
                "ProductOptionToTaxCodeMappingCsvParser: missing product_option_token or recommended_avatax_code: $line",
            )
            return null
        }
        val productOptionToken = parseProductOptionToken(productOptionTokenStr)
        if (productOptionToken == null) {
            logger.warn(
                "ProductOptionToTaxCodeMappingCsvParser: invalid product_option_token: $productOptionTokenStr",
            )
            return null
        }
        return ProductOptionToTaxCodeMappingRow(
            productOptionToken = productOptionToken,
            recommendedAvataxCode = recommendedAvataxCode,
        )
    }

    /** If value is "PC040202 description...", returns "PC040202". */
    private fun extractAvataxCode(value: String): String {
        val trimmed = value.trim()
        val firstSpace = trimmed.indexOf(' ')
        return if (firstSpace > 0) trimmed.substring(0, firstSpace) else trimmed
    }

    /** Whole cell may be token (po_xxx) or composite (e.g. "...po_88pkvql"). */
    private fun parseProductOptionToken(value: String): Token<PRODUCT_OPTION>? {
        val direct = value.toTokenOrNull<PRODUCT_OPTION>()
        if (direct != null) return direct
        val poPrefix = value.indexOf("po_")
        if (poPrefix < 0) return null
        val rest = value.substring(poPrefix)
        val tokenPart = rest.takeWhile { it.isLetterOrDigit() || it == '_' }
        return tokenPart.ifBlank { null }?.toTokenOrNull<PRODUCT_OPTION>()
    }
}
