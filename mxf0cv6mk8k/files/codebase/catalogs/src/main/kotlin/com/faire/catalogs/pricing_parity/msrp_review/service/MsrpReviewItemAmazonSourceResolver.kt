package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession

/**
 * Bulk lookup for whether an MSRP review item is Amazon-sourced: true IFF any of the item's option
 * price rows has source AMAZON. Callers share this so Initial/QA submit does not repeat the two
 * queries per gated field (Brand Match, Seller Name).
 */
internal object MsrpReviewItemAmazonSourceResolver {
    /**
     * The two lookups [fetchContext] resolves, kept together so a single fetch can answer both
     * "which items are Amazon-sourced" (via [amazonSourcedItemTokens]) and, for callers that need
     * per-option detail (e.g. the QA-hold decision), the raw option and price rows themselves.
     */
    class AmazonSourceContext internal constructor(
        val optionsByItemToken: Map<Token<MSRP_REVIEW_ITEM>, List<DbMsrpReviewItemProductOption>>,
        val priceByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, DbCatalogProductUniverseProductOptionPrice>,
    ) {
        fun amazonSourcedItemTokens(): Set<Token<MSRP_REVIEW_ITEM>> {
            return buildSet {
                for ((itemToken, options) in optionsByItemToken) {
                    val isAmazonSourced = options.any { option ->
                        priceByToken[option.productUniversePriceToken]?.source ==
                            ProductUniverseProductOptionPriceSource.AMAZON
                    }
                    if (isAmazonSourced) {
                        add(itemToken)
                    }
                }
            }
        }
    }

    /**
     * Fetches the options-by-item-token and price-by-token rows backing [reviewItemTokens], so a
     * caller that needs both the Amazon-sourced set and per-option detail (option-to-price mapping,
     * reference MSRP) can do so from a single pair of queries.
     */
    fun fetchContext(
        session: ReadSession,
        reviewItemTokens: Collection<Token<MSRP_REVIEW_ITEM>>,
    ): AmazonSourceContext {
        if (reviewItemTokens.isEmpty()) return AmazonSourceContext(mapOf(), mapOf())

        val optionsByItemToken = MsrpReviewItemQueries.fetchProductOptionsByTokens(
            session,
            reviewItemTokens.toSet(),
        )
        val priceTokens = optionsByItemToken.values.asSequence()
            .flatten()
            .mapToSet { it.productUniversePriceToken }
        val priceByToken = ProductUniverseProductOptionPriceQueries.findByTokens(session, priceTokens)
            .associateBy { it.token }

        return AmazonSourceContext(optionsByItemToken, priceByToken)
    }

    fun amazonSourcedItemTokens(
        session: ReadSession,
        reviewItemTokens: Collection<Token<MSRP_REVIEW_ITEM>>,
    ): Set<Token<MSRP_REVIEW_ITEM>> = fetchContext(session, reviewItemTokens).amazonSourcedItemTokens()
}
