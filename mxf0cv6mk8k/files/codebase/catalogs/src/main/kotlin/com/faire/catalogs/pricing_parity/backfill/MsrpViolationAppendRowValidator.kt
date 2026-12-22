package com.faire.catalogs.pricing_parity.backfill

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Checks that a CSV row carries every field needed to create a new MSRP violation price row.
 *
 * Parsing only guarantees the identifier fields, which is enough for a `MODIFY_EXISTING` backfill
 * that updates a subset of columns. Creating a new row instead requires the full set of mandatory
 * fields, so this completeness check exists solely for the `APPEND_NEW` path.
 */
internal object MsrpViolationAppendRowValidator {

    /**
     * Returns the required fields of [row] when all of them are present, or `null` (after logging a
     * warning) when any required field is missing, so the caller can skip an incomplete row instead
     * of persisting a half-populated one.
     */
    fun validate(row: MsrpViolationCsvRow): AppendRequiredFields? {
        val productToken = row.productToken
        val brandToken = row.brandToken
        val referenceMsrp = row.referenceMsrp
        val source = row.source
        val capturedAt = row.capturedAt
        val status = row.status
        val issueType = row.issueType
        if (productToken == null ||
            brandToken == null ||
            referenceMsrp == null ||
            source == null ||
            capturedAt == null ||
            status == null ||
            issueType == null
        ) {
            logger.warn(
                "MsrpViolationBackfill APPEND_NEW: missing required fields, skipping row",
                mapOf(
                    "productOptionToken" to row.productOptionToken.id,
                    "canonicalCrawlToken" to row.canonicalCrawlToken,
                    "productToken" to (productToken?.id ?: "null"),
                    "brandToken" to (brandToken?.id ?: "null"),
                    "referenceMsrp" to (referenceMsrp?.toString() ?: "null"),
                    "source" to (source?.name ?: "null"),
                    "capturedAt" to (capturedAt?.toString() ?: "null"),
                    "status" to (status?.name ?: "null"),
                    "issueType" to (issueType?.name ?: "null"),
                ),
            )
            return null
        }
        return AppendRequiredFields(
            productToken = productToken,
            brandToken = brandToken,
            referenceMsrp = referenceMsrp,
            source = source,
            capturedAt = capturedAt,
            status = status,
            issueType = issueType,
        )
    }
}

/** The subset of [MsrpViolationCsvRow] fields that are required to create a new row. */
internal data class AppendRequiredFields(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val referenceMsrp: FaireMoney,
    val source: ProductUniverseProductOptionPriceSource,
    val capturedAt: DateTime,
    val status: ProductUniverseProductOptionPriceStatus,
    val issueType: ProductUniverseProductOptionPriceIssueType,
)
