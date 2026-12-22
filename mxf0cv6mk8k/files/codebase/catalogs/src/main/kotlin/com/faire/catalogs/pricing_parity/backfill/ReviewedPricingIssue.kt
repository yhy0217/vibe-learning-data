package com.faire.catalogs.pricing_parity.backfill
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Parsed reviewer CSV row for [ReviewedPricingIssuesBackfill]. Maps [decision] to the target DB status.
 */
internal data class ReviewedPricingIssue(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val canonicalCrawlToken: String,
    val decision: ReviewedPricingIssuesDecision,
) {
    fun targetStatus(): ProductUniverseProductOptionPriceStatus = when (decision) {
        ReviewedPricingIssuesDecision.VALID -> ProductUniverseProductOptionPriceStatus.PENDING
        ReviewedPricingIssuesDecision.INVALID -> ProductUniverseProductOptionPriceStatus.INVALID
    }
}

internal enum class ReviewedPricingIssuesDecision {
    VALID,
    INVALID,
    ;

    companion object {
        fun from(raw: String): ReviewedPricingIssuesDecision? = when (raw) {
            "valid" -> VALID
            "invalid" -> INVALID
            else -> null
        }
    }
}
