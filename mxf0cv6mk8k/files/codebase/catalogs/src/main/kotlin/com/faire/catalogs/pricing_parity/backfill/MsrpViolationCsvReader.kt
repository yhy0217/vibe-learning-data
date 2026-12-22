package com.faire.catalogs.pricing_parity.backfill

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.opencsv.CSVParser
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.io.IOException
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Parses lines from the MSRP violation CSV into [MsrpViolationCsvRow] instances.
 *
 * The CSV has a mandatory header row that must be validated via [validateHeader] before
 * data rows are parsed. Blank lines are silently skipped. Data rows with missing or
 * invalid required fields are skipped with a warning.
 */
internal object MsrpViolationCsvReader {

    /**
     * Columns of the MSRP violation CSV, in file order. The declaration order is the column
     * order: each entry's [ordinal] is its index in a parsed row, and [headerName] is the
     * literal header cell. This is the single source of truth for both header validation and
     * index-based field access.
     */
    enum class Column(val headerName: String) {
        PRODUCT_OPTION_TOKEN("product_option_token"),
        PRODUCT_TOKEN("product_token"),
        BRAND_TOKEN("brand_token"),
        REFERENCE_MSRP_MINOR("reference_msrp_minor"),
        CURRENCY("currency"),
        SOURCE("source"),
        PAGE_OPTION_TOKEN("page_option_token"),
        CANONICAL_CRAWL_TOKEN("canonical_crawl_token"),
        CAPTURED_AT("captured_at"),
        STATUS("status"),
        RANKING_SCORE("ranking_score"),
        IS_EGREGIOUS("is_egregious"),
        SOURCE_URL("source_url"),
        ISSUE_TYPE("issue_type"),
        SOURCE_PRODUCT_OPTION_NAME("source_product_option_name"),
        ;

        /** Reads and trims this column's cell from a parsed [row]. */
        fun readValueFromRow(row: List<String>): String = row[ordinal].trim()
    }

    private val EXPECTED_HEADER_ORDER: List<String> = Column.entries.map { it.headerName }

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
        require(cells == EXPECTED_HEADER_ORDER) {
            "MsrpViolationBackfill: CSV header does not match expected columns. " +
                "Expected: $EXPECTED_HEADER_ORDER, got: $cells"
        }
    }

    /**
     * Parses [rawLine] into a [MsrpViolationCsvRow].
     *
     * Validation here is limited to the identifier fields ([Column.PRODUCT_OPTION_TOKEN],
     * [Column.CANONICAL_CRAWL_TOKEN]) needed to locate the row; rows missing or with an invalid
     * identifier are skipped with a warning. Remaining fields are parsed best-effort and may be
     * `null`, since a `MODIFY_EXISTING` backfill only supplies the fields it wants to change.
     * Required-field enforcement for new rows happens when the row is created.
     *
     * Returns `null` for blank lines and rows with missing/invalid identifiers (with a warning
     * logged). Header lines must be validated separately via [validateHeader] before calling this
     * method; they must not be passed here.
     */
    fun parse(rawLine: String): MsrpViolationCsvRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        // Quote-aware split so a quoted comma (e.g. in a source_url path/query) stays in one cell
        // instead of inflating the column count. A fresh CSVParser is used per call because it is
        // stateful and the reader may run concurrently across backfill batches.
        val cells = try {
            CSVParser().parseLine(line).toList()
        } catch (e: IOException) {
            logger.warn(
                "MsrpViolationBackfill: malformed CSV row, skipping row",
                mapOf("rawLine" to line),
                e,
            )
            return null
        }

        if (cells.size != Column.entries.size) {
            logger.warn(
                "MsrpViolationBackfill: unexpected column count, skipping row",
                mapOf(
                    "expected" to Column.entries.size,
                    "actual" to cells.size,
                    "rawLine" to line,
                ),
            )
            return null
        }

        val productOptionTokenStr = Column.PRODUCT_OPTION_TOKEN.readValueFromRow(cells)
        val canonicalCrawlToken = Column.CANONICAL_CRAWL_TOKEN.readValueFromRow(cells)

        val productOptionToken = productOptionTokenStr.toTokenOrNull<PRODUCT_OPTION>()
        if (productOptionToken == null || canonicalCrawlToken.isEmpty()) {
            logger.warn(
                "MsrpViolationBackfill: missing or invalid match keys, skipping row",
                mapOf(
                    "productOptionToken" to productOptionTokenStr,
                    "canonicalCrawlToken" to canonicalCrawlToken,
                    "rawLine" to line,
                ),
            )
            return null
        }

        val referenceMsrpMinor = Column.REFERENCE_MSRP_MINOR.readValueFromRow(cells).toLongOrNull()
        val currencyStr = Column.CURRENCY.readValueFromRow(cells)
        // A reference MSRP needs both an amount and a currency; treat a partial pair as absent so a
        // MODIFY_EXISTING row that omits the price simply leaves the existing value untouched.
        val referenceMsrp = if (referenceMsrpMinor != null && currencyStr.isNotEmpty()) {
            FaireMoney(amountCents = referenceMsrpMinor, currency = currencyStr)
        } else {
            null
        }

        val pageOptionToken = Column.PAGE_OPTION_TOKEN.readValueFromRow(cells).takeIf { it.isNotEmpty() }
        val rankingScore = Column.RANKING_SCORE.readValueFromRow(cells).toDoubleOrNull()
        val isEgregious = Column.IS_EGREGIOUS.readValueFromRow(cells).toBooleanStrictOrNull()
        val sourceUrl = Column.SOURCE_URL.readValueFromRow(cells).takeIf { it.isNotEmpty() }

        return MsrpViolationCsvRow(
            productOptionToken = productOptionToken,
            canonicalCrawlToken = canonicalCrawlToken,
            productToken = Column.PRODUCT_TOKEN.readValueFromRow(cells).toTokenOrNull<PRODUCT>(),
            brandToken = Column.BRAND_TOKEN.readValueFromRow(cells).toTokenOrNull<BRAND>(),
            referenceMsrp = referenceMsrp,
            source = Column.SOURCE.readValueFromRow(cells).toSourceOrNull(),
            pageOptionToken = pageOptionToken,
            capturedAt = Column.CAPTURED_AT.readValueFromRow(cells).toDateTimeOrNull(),
            status = Column.STATUS.readValueFromRow(cells).toStatusOrNull(),
            rankingScore = rankingScore,
            isEgregious = isEgregious,
            sourceUrl = sourceUrl,
            issueType = Column.ISSUE_TYPE.readValueFromRow(cells).toIssueTypeOrNull(),
            sourceProductOptionName = Column.SOURCE_PRODUCT_OPTION_NAME.readValueFromRow(cells).takeIf { it.isNotEmpty() },
        )
    }

    private fun String.toIssueTypeOrNull(): ProductUniverseProductOptionPriceIssueType? {
        return ProductUniverseProductOptionPriceIssueType.entries.firstOrNull {
            it.name.equals(this, ignoreCase = true)
        }
    }

    private fun String.toSourceOrNull(): ProductUniverseProductOptionPriceSource? {
        return ProductUniverseProductOptionPriceSource.entries.firstOrNull {
            it.name.equals(this, ignoreCase = true)
        }
    }

    private fun String.toStatusOrNull(): ProductUniverseProductOptionPriceStatus? {
        return ProductUniverseProductOptionPriceStatus.entries.firstOrNull {
            it.name.equals(this, ignoreCase = true)
        }
    }

    private fun String.toDateTimeOrNull(): DateTime? {
        return try {
            DateTime(Instant.parse(this).toEpochMilli(), DateTimeZone.UTC)
        } catch (e: Exception) {
            null
        }
    }
}
