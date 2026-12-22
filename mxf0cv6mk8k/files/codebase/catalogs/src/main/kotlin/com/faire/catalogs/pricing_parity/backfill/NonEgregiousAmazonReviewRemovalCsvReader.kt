package com.faire.catalogs.pricing_parity.backfill

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.opencsv.CSVParser
import java.io.IOException

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

internal object NonEgregiousAmazonReviewRemovalCsvReader {

    enum class Column {
        PRODUCT_OPTION_TOKEN,
        BRAND_TOKEN,
        BRAND_NAME,
        CONFIDENCE,
        IS_EGREGIOUS,
        PRICE_DIFF,
        GMV_180D,
        ;

        fun readValueFromRow(row: List<String>): String = row[ordinal].trim()
    }

    private val EXPECTED_HEADER: List<String> = Column.entries.map { it.name }

    fun isHeaderLine(line: String): Boolean {
        return line.trim().trimStart('"').startsWith(Column.PRODUCT_OPTION_TOKEN.name, ignoreCase = true)
    }

    fun validateHeader(line: String) {
        val cells = splitCells(line).map { it.trim().uppercase() }
        require(cells == EXPECTED_HEADER) {
            "NonEgregiousAmazonReviewRemovalBackfill: CSV header does not match expected columns. " +
                "Expected: $EXPECTED_HEADER, got: $cells"
        }
    }

    fun parse(rawLine: String): NonEgregiousAmazonReviewRemovalCsvRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val cells = try {
            splitCells(line)
        } catch (e: IOException) {
            logger.warn(
                "NonEgregiousAmazonReviewRemovalBackfill: malformed CSV row, skipping row",
                mapOf("rawLine" to line),
                e,
            )
            return null
        }
        if (cells.size != Column.entries.size) {
            logger.warn(
                "NonEgregiousAmazonReviewRemovalBackfill: unexpected column count, skipping row",
                mapOf(
                    "expected" to Column.entries.size,
                    "actual" to cells.size,
                    "rawLine" to line,
                ),
            )
            return null
        }

        val productOptionToken = Column.PRODUCT_OPTION_TOKEN.readValueFromRow(cells).toTokenOrNull<PRODUCT_OPTION>()
        if (productOptionToken == null) {
            logger.warn(
                "NonEgregiousAmazonReviewRemovalBackfill: invalid product option token, skipping row",
                mapOf("rawLine" to line),
            )
            return null
        }

        return NonEgregiousAmazonReviewRemovalCsvRow(productOptionToken = productOptionToken)
    }

    private fun splitCells(line: String): List<String> = CSVParser().parseLine(line.trim()).toList()
}

internal data class NonEgregiousAmazonReviewRemovalCsvRow(
    val productOptionToken: Token<PRODUCT_OPTION>,
)
