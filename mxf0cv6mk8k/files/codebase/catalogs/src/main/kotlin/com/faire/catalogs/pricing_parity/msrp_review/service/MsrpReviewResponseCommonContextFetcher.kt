package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueSourceMappings
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.product.pricing.MispricingIssueSource

/** Brand, product, option, and pricing data shared by all review response assemblers. */
internal data class MsrpReviewResponseCommonContext(
    val auditToken: Token<MSRP_REVIEW_AUDIT>,
    val brandToken: Token<BRAND>,
    val brandName: String?,
    val dbOptionsByItemToken: Map<Token<MSRP_REVIEW_ITEM>, List<DbMsrpReviewItemProductOption>>,
    val productSummaryByToken: Map<Token<PRODUCT>, ProductQueries.ProductNameAndUnitMultiplier>,
    val faireMsrpPriceByOptionToken: Map<Token<PRODUCT_OPTION>, FaireMoney?>,
    val productUniversePricesByToken:
    Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, DbCatalogProductUniverseProductOptionPrice>,
    /** Unique price-capture source for this batch, or null if none / mixed. */
    val source: MispricingIssueSource?,
)

/**
 * Loads the brand, product, option, and pricing data needed to assemble a review response for a
 * batch of review items, regardless of whether the batch is for initial review, QA review, or the
 * audit detail view.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpReviewResponseCommonContextFetcher {
    fun load(session: ReadSession, dbItems: List<DbMsrpReviewItem>): MsrpReviewResponseCommonContext {
        val dbFirstItem = dbItems.first()
        val auditToken = dbFirstItem.auditToken
        val brandToken = dbFirstItem.audit.brandToken
        val (brandName, brandShopCurrency) = BrandQueries.getNameAndShopCurrencyByToken(session, brandToken)

        val itemTokens = dbItems.mapToSet { it.token }
        val dbOptionsByItemToken = MsrpReviewItemQueries.fetchProductOptionsByTokens(session, itemTokens)
        val productTokens = dbOptionsByItemToken.values.asSequence().flatten()
            .mapToSet { it.productOption.productToken }
        val productSummaryByToken = ProductQueries.findNameAndUnitMultiplierByTokens(session, productTokens)
        val allOptionTokens = dbOptionsByItemToken.values.asSequence().flatten()
            .mapToSet { it.productOptionToken }
        val faireMsrpPriceByOptionToken = ProductOptionPriceQueries.findRetailPricesByProductOptionTokens(
            session = session,
            productOptionTokens = allOptionTokens,
            currency = brandShopCurrency,
        )

        val priceTokens = dbOptionsByItemToken.values.asSequence().flatten()
            .mapToSet { it.productUniversePriceToken }
        val productUniversePricesByToken = ProductUniverseProductOptionPriceQueries
            .findByTokens(session, priceTokens)
            .associateBy { it.token }

        return MsrpReviewResponseCommonContext(
            auditToken = auditToken,
            brandToken = brandToken,
            brandName = brandName,
            dbOptionsByItemToken = dbOptionsByItemToken,
            productSummaryByToken = productSummaryByToken,
            faireMsrpPriceByOptionToken = faireMsrpPriceByOptionToken,
            productUniversePricesByToken = productUniversePricesByToken,
            source = productUniversePricesByToken.values.mapToSet { it.source }.singleOrNull()
                ?.let { MispricingIssueSourceMappings.toMispricingIssueSource(it) },
        )
    }
}
