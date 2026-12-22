package com.faire.catalogs.pricing_parity.backfill

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.common.toTokenOrNull
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.joda.time.DateTime
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)
private val GSON = Gson()
private val METADATA_MAP_TYPE = object : TypeToken<Map<String, String>>() {}.type
private const val COOLDOWN_BLOCK_EXPIRES_AT_KEY = "cooldown_block_expires_at"

internal object BrandPricingIssueCycleCsvReader {

    enum class Column(val headerName: String) {
        TOKEN("token"),
        BRAND_TOKEN("brand_token"),
        PROGRAM("program"),
        WINDOW_START("window_start"),
        WINDOW_END("window_end"),
        CLOSE_REASON("close_reason"),
        COOLDOWN_STARTS_AT("cooldown_starts_at"),
        ACTION_DEADLINE_AT("action_deadline_at"),
        COUNT_AS_VIOLATION("count_as_violation"),
        FIRST_INGESTION("first_ingestion"),
        LAST_INGESTION("last_ingestion"),
        FIRST_CAPTURE_AT("first_capture_at"),
        LAST_CAPTURE_AT("last_capture_at"),
        METADATA("metadata"),
        ;

        fun readValueFromRow(row: List<String>): String = row[ordinal].trim()
    }

    private val EXPECTED_HEADER_ORDER: List<String> = Column.entries.map { it.headerName }

    private val HEADER_NAMES: Set<String> = Column.entries.mapToSet { it.headerName.lowercase() }

    private val DATE_TIME_COLUMNS: List<Column> = listOf(
        Column.WINDOW_START,
        Column.WINDOW_END,
        Column.COOLDOWN_STARTS_AT,
        Column.ACTION_DEADLINE_AT,
        Column.FIRST_INGESTION,
        Column.LAST_INGESTION,
        Column.FIRST_CAPTURE_AT,
        Column.LAST_CAPTURE_AT,
    )

    fun isHeaderLine(line: String): Boolean {
        val firstCell = line.trim().substringBefore(",").trim()
        return firstCell.lowercase() in HEADER_NAMES
    }

    fun parseCycleTokenLine(rawLine: String): Token<BRAND_PRICING_ISSUE_CYCLE>? {
        val line = rawLine.trim()
        if (line.isEmpty() || isHeaderLine(line)) {
            return null
        }

        val cycleToken = line.toTokenOrNull<BRAND_PRICING_ISSUE_CYCLE>()
        if (cycleToken == null) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: invalid cycle token, skipping row",
                CustomLogDetails.metadata("rawLine" to line),
            )
        }
        return cycleToken
    }

    fun validateHeader(line: String) {
        val cells = line.trim().split(",").map { it.trim() }
        require(cells == EXPECTED_HEADER_ORDER) {
            "BrandPricingIssueCycleCsvBackfill: CSV header does not match expected columns. " +
                "Expected: $EXPECTED_HEADER_ORDER, got: $cells"
        }
    }

    fun parse(rawLine: String): BrandPricingIssueCycleCsvRow? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null

        val cells = line.split(",", limit = Column.entries.size)
        if (cells.size != Column.entries.size) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: unexpected column count, skipping row",
                CustomLogDetails.metadata(
                    "expected" to Column.entries.size,
                    "actual" to cells.size,
                    "rawLine" to line,
                ),
            )
            return null
        }

        val dateTimesByColumn = linkedMapOf<Column, DateTime?>()
        for (column in DATE_TIME_COLUMNS) {
            val raw = column.readValueFromRow(cells)
            if (raw.isEmpty()) {
                dateTimesByColumn[column] = null
                continue
            }
            val parsed = raw.toDateTimeOrNull()
            if (parsed == null) {
                logger.warn(
                    "BrandPricingIssueCycleCsvBackfill: invalid timestamp, skipping row",
                    CustomLogDetails.metadata(
                        "field" to column.headerName,
                        "value" to raw,
                        "rawLine" to line,
                    ),
                )
                return null
            }
            dateTimesByColumn[column] = parsed
        }

        val cycleToken = Column.TOKEN.readValueFromRow(cells).toTokenOrNull<BRAND_PRICING_ISSUE_CYCLE>()
        val brandTokenStr = Column.BRAND_TOKEN.readValueFromRow(cells)
        val brandToken = brandTokenStr.toTokenOrNull<BRAND>()
        val program = Column.PROGRAM.readValueFromRow(cells).toProgramOrNull()
        val windowStart = dateTimesByColumn.getValue(Column.WINDOW_START)
        if (brandToken == null || program == null || windowStart == null) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: missing or invalid required fields, skipping row",
                CustomLogDetails.metadata(
                    "brandToken" to brandTokenStr,
                    "program" to Column.PROGRAM.readValueFromRow(cells),
                    "windowStart" to Column.WINDOW_START.readValueFromRow(cells),
                    "rawLine" to line,
                ),
            )
            return null
        }

        val closeReasonStr = Column.CLOSE_REASON.readValueFromRow(cells)
        val closeReason = closeReasonStr.toCloseReasonOrNull()
        if (closeReasonStr.isNotEmpty() && closeReason == null) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: invalid close_reason, skipping row",
                CustomLogDetails.metadata(
                    "closeReason" to closeReasonStr,
                    "rawLine" to line,
                ),
            )
            return null
        }

        val countAsViolation = Column.COUNT_AS_VIOLATION.readValueFromRow(cells).toCountAsViolationOrNull()
        if (countAsViolation == null) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: invalid count_as_violation, skipping row",
                CustomLogDetails.metadata(
                    "countAsViolation" to Column.COUNT_AS_VIOLATION.readValueFromRow(cells),
                    "rawLine" to line,
                ),
            )
            return null
        }

        val metadata = Column.METADATA.readValueFromRow(cells).toMetadataMapOrNull()
        if (metadata == null) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: invalid metadata JSON, skipping row",
                CustomLogDetails.metadata(
                    "metadata" to Column.METADATA.readValueFromRow(cells),
                    "rawLine" to line,
                ),
            )
            return null
        }

        val cooldownBlockExpiresAtStr = metadata[COOLDOWN_BLOCK_EXPIRES_AT_KEY]
        val cooldownBlockExpiresAt = cooldownBlockExpiresAtStr?.toDateTimeOrNull()
        if (cooldownBlockExpiresAtStr != null && cooldownBlockExpiresAt == null) {
            logger.warn(
                "BrandPricingIssueCycleCsvBackfill: invalid timestamp, skipping row",
                CustomLogDetails.metadata(
                    "field" to COOLDOWN_BLOCK_EXPIRES_AT_KEY,
                    "value" to cooldownBlockExpiresAtStr,
                    "rawLine" to line,
                ),
            )
            return null
        }

        return BrandPricingIssueCycleCsvRow(
            cycleToken = cycleToken,
            brandToken = brandToken,
            program = program,
            windowStart = windowStart,
            windowEnd = dateTimesByColumn.getValue(Column.WINDOW_END),
            closeReason = closeReason,
            cooldownStartsAt = dateTimesByColumn.getValue(Column.COOLDOWN_STARTS_AT),
            actionDeadlineAt = dateTimesByColumn.getValue(Column.ACTION_DEADLINE_AT),
            countAsViolation = countAsViolation,
            firstIngestion = dateTimesByColumn.getValue(Column.FIRST_INGESTION),
            lastIngestion = dateTimesByColumn.getValue(Column.LAST_INGESTION),
            firstCaptureAt = dateTimesByColumn.getValue(Column.FIRST_CAPTURE_AT),
            lastCaptureAt = dateTimesByColumn.getValue(Column.LAST_CAPTURE_AT),
            audit = metadata - COOLDOWN_BLOCK_EXPIRES_AT_KEY,
            cooldownBlockExpiresAt = cooldownBlockExpiresAt,
        )
    }

    private fun String.toProgramOrNull(): PricingProgram? =
        PricingProgram.entries.firstOrNull { it.name.equals(this, ignoreCase = true) }

    private fun String.toCloseReasonOrNull(): BrandPricingIssueCycleCloseReason? =
        BrandPricingIssueCycleCloseReason.entries.firstOrNull { it.name.equals(this, ignoreCase = true) }

    private fun String.toCountAsViolationOrNull(): Boolean? {
        if (isEmpty()) return false
        return lowercase().toBooleanStrictOrNull()
    }

    private fun String.toMetadataMapOrNull(): Map<String, String>? {
        if (isEmpty()) return mapOf()
        return try {
            GSON.fromJson(this, METADATA_MAP_TYPE)
        } catch (_: Exception) {
            null
        }
    }

    private fun String.toDateTimeOrNull(): DateTime? {
        if (isEmpty()) return null
        return try {
            Instant.parse(this).toEpochMilli().toDateTime()
        } catch (_: Exception) {
            null
        }
    }
}

internal data class BrandPricingIssueCycleCsvRow(
    val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>?,
    val brandToken: Token<BRAND>,
    val program: PricingProgram,
    val windowStart: DateTime,
    val windowEnd: DateTime?,
    val closeReason: BrandPricingIssueCycleCloseReason?,
    val cooldownStartsAt: DateTime?,
    val actionDeadlineAt: DateTime?,
    val countAsViolation: Boolean,
    val firstIngestion: DateTime?,
    val lastIngestion: DateTime?,
    val firstCaptureAt: DateTime?,
    val lastCaptureAt: DateTime?,
    val audit: Map<String, String>,
    val cooldownBlockExpiresAt: DateTime?,
)
