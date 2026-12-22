package com.faire.catalogs.pricing_parity.backfill

import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.opencsv.CSVParser
import java.io.IOException

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Parses lines from the MSRP review assignment CSV into [MsrpReviewAssignmentCsvRow] instances.
 *
 * The CSV has a mandatory header row that must be validated via [validateHeader] before data rows
 * are parsed. Blank lines are silently skipped. Data rows with a missing or invalid `review_token`
 * are skipped with a warning; the reviewer columns are optional and left `null` when blank.
 */
internal object MsrpReviewAssignmentCsvReader {

    /**
     * Columns of the MSRP review assignment CSV, in file order. The declaration order is the
     * column order: each entry's [ordinal] is its index in a parsed row, and [headerName] is the
     * literal header cell. This is the single source of truth for both header validation and
     * index-based field access.
     */
    enum class Column(val headerName: String) {
        REVIEW_TOKEN("review_token"),
        INITIAL_REVIEWER_TOKEN("initial_reviewer_token"),
        QA_REVIEWER_TOKEN("qa_reviewer_token"),
        ;

        /** Reads and trims this column's cell from a parsed [row]. */
        fun readValueFromRow(row: List<String>): String = row[ordinal].trim()
    }

    private val EXPECTED_HEADER_ORDER: List<String> = Column.entries.map { it.headerName.lowercase() }

    private val HEADER_NAMES: Set<String> = Column.entries.mapToSet { it.headerName.lowercase() }

    /** Returns true if [line]'s first cell is a known column header name, identifying it as the header row. */
    fun isHeaderLine(line: String): Boolean {
        val firstCell = line.trim().substringBefore(",").trim()
        return firstCell.lowercase() in HEADER_NAMES
    }

    /**
     * Validates that [line] exactly matches the expected header columns in order.
     * Throws [IllegalArgumentException] on any column-name or column-order mismatch,
     * causing the backfill to fail fast rather than silently mis-parse by index.
     */
    fun validateHeader(line: String) {
        val cells = line.trim().split(",").map { it.trim() }
        require(cells.map { it.lowercase() } == EXPECTED_HEADER_ORDER) {
            "MsrpReviewAssignmentBackfill: CSV header does not match expected columns. " +
                "Expected: $EXPECTED_HEADER_ORDER, got: $cells"
        }
    }

    /**
     * Parses [rawLine] into a [MsrpReviewAssignmentCsvRow].
     *
     * Returns `null` for blank lines, rows with an unexpected column count, or a missing/invalid
     * `review_token`, logging a warning in each skipped case. The reviewer token columns are parsed
     * best-effort and stay `null` when blank or malformed. Header lines must be validated separately
     * via [validateHeader] before calling this method; they must not be passed here.
     */
    fun parse(rawLine: String): MsrpReviewAssignmentCsvRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        // Quote-aware split so a quoted comma stays in one cell instead of inflating the column
        // count. A fresh CSVParser is used per call because it is stateful and the reader may run
        // concurrently across backfill batches.
        val cells = try {
            CSVParser().parseLine(line).toList()
        } catch (e: IOException) {
            logger.warn(
                "MsrpReviewAssignmentBackfill: malformed CSV row, skipping row",
                mapOf("rawLine" to line),
                e,
            )
            return null
        }

        if (cells.size != Column.entries.size) {
            logger.warn(
                "MsrpReviewAssignmentBackfill: unexpected column count, skipping row",
                mapOf(
                    "expected" to Column.entries.size,
                    "actual" to cells.size,
                    "rawLine" to line,
                ),
            )
            return null
        }

        val reviewTokenStr = Column.REVIEW_TOKEN.readValueFromRow(cells)
        val reviewToken = reviewTokenStr.toTokenOrNull<MSRP_REVIEW_ITEM>()
        if (reviewToken == null) {
            logger.warn(
                "MsrpReviewAssignmentBackfill: missing or invalid review_token, skipping row",
                mapOf("reviewToken" to reviewTokenStr, "rawLine" to line),
            )
            return null
        }

        return MsrpReviewAssignmentCsvRow(
            reviewToken = reviewToken,
            initialReviewerToken = parseOptionalUserToken(
                cellValue = Column.INITIAL_REVIEWER_TOKEN.readValueFromRow(cells),
                columnName = Column.INITIAL_REVIEWER_TOKEN.headerName,
                rawLine = line,
            ),
            qaReviewerToken = parseOptionalUserToken(
                cellValue = Column.QA_REVIEWER_TOKEN.readValueFromRow(cells),
                columnName = Column.QA_REVIEWER_TOKEN.headerName,
                rawLine = line,
            ),
        )
    }

    private fun parseOptionalUserToken(
        cellValue: String,
        columnName: String,
        rawLine: String,
    ): Token<USER>? {
        if (cellValue.isEmpty()) return null
        val token = cellValue.toTokenOrNull<USER>()
        if (token == null) {
            logger.warn(
                "MsrpReviewAssignmentBackfill: invalid reviewer token, skipping assignment",
                mapOf("column" to columnName, "value" to cellValue, "rawLine" to rawLine),
            )
        }
        return token
    }
}

internal data class MsrpReviewAssignmentCsvRow(
    val reviewToken: Token<MSRP_REVIEW_ITEM>,
    val initialReviewerToken: Token<USER>?,
    val qaReviewerToken: Token<USER>?,
)
