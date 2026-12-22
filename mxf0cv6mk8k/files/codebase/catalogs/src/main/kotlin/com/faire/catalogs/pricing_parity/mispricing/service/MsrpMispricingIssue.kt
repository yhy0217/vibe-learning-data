package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import org.joda.time.DateTime

/**
 * The internal domain model for a single MSRP mispricing issue: the fully-specified inputs
 * [MsrpMispricingIssueService.create] validates and persists, shared by every create path.
 * [issueType] is required so an issue can never be created with a silently-null issue type.
 */
internal data class MsrpMispricingIssue(
    val brandToken: Token<BRAND>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productToken: Token<PRODUCT>,
    val referenceMsrpCents: Long,
    val currency: String,
    val pageOptionToken: String?,
    val canonicalCrawlToken: String?,
    val capturedAt: DateTime,
    val status: ProductUniverseProductOptionPriceStatus,
    val rankingScore: Double?,
    val isEgregious: Boolean?,
    val sourceUrl: String?,
    val sellerRelationship: ProductUniverseProductOptionPriceSellerRelationship?,
    val source: ProductUniverseProductOptionPriceSource,
    val issueType: ProductUniverseProductOptionPriceIssueType,
    val sourceProductOptionName: String?,
) {
    /** The (product option, canonical crawl token) pair that deduplicates issues, or `null` without a crawl token. */
    val issueKey: Pair<Token<PRODUCT_OPTION>, String>?
        get() = canonicalCrawlToken?.let { productOptionToken to it }
}
