package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries.BrandAuditTokenAndState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries.ReviewItemProductOptionWithProductUniversePrice
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.FaireMoney

/**
 * Looks up existing reviews and registers new-review drafts for a brand's active audit while
 * the assigner places candidate prices. One instance per brand, per assigner run.
 */
internal class MsrpReviewBrandAuditLookup(
    val brandToken: Token<BRAND>,
    val activeAudit: BrandAuditTokenAndState?,
    relatedReviewOptionRows: List<ReviewItemProductOptionWithProductUniversePrice>,
    private val faireRetailPriceByOptionToken: Map<Token<PRODUCT_OPTION>, FaireMoney>,
) {
    private val reviewsByOptionToken: MutableMap<Token<PRODUCT_OPTION>, ExistingReview> = mutableMapOf()
    private val reviewsByPriceGroupingKey: MutableMap<ProductOptionPriceGroupingKey, ExistingReview> = mutableMapOf()
    private val draftsByPriceGroupingKey: MutableMap<ProductOptionPriceGroupingKey, DraftNewReview> = mutableMapOf()

    init {
        relatedReviewOptionRows.groupBy { it.reviewItemToken }.forEach { (reviewItemToken, rows) ->
            // One option per review is enough to build the review's grouping key — options on
            // the same review are expected to share the same Faire retail price and reference
            // MSRP. Pick the smallest option token so the choice matches the representative the
            // query layer also picked deterministically.
            val representativePriceRow = rows.minBy { it.productOptionToken }
            val productOptionTokens = rows.map { it.productOptionToken }
            val review = ExistingReview(
                token = reviewItemToken,
                priceGroupingKey = ProductOptionPriceGroupingKey(
                    productToken = representativePriceRow.productToken,
                    faireRetailPrice = faireRetailPriceByOptionToken[representativePriceRow.productOptionToken],
                    referenceMsrp = representativePriceRow.referenceMsrp,
                ),
                productOptionTokens = productOptionTokens,
            )
            for (optionToken in productOptionTokens) {
                reviewsByOptionToken[optionToken] = review
            }
            reviewsByPriceGroupingKey[review.priceGroupingKey] = review
        }
    }

    /** The review currently covering [price]'s option under the active audit, or null. */
    fun findReviewByPriceOptionToken(price: MsrpReviewCandidatePrice): ExistingReview? =
        reviewsByOptionToken[price.productOptionToken]

    /**
     * The review currently grouped with [price] under the active audit (same product,
     * Faire-side retail price, and reference MSRP), or null.
     */
    fun findReviewMatchingPrice(price: MsrpReviewCandidatePrice): ExistingReview? =
        reviewsByPriceGroupingKey[getPriceGroupingKeyFor(price)]

    /**
     * Records that [review]'s effective grouping has shifted because the price under one of
     * its options was just re-pointed to [newPrice]. Both indexes are kept in sync.
     *
     * Options on a multi-option review that previously shared a price can end up with
     * diverging prices after a re-point. This is rare; reviewers handle it by escalating
     * the review.
     */
    fun onReviewPriceReplaced(review: ExistingReview, newPrice: MsrpReviewCandidatePrice) {
        val previousPriceGroupingKey = review.priceGroupingKey
        val newPriceGroupingKey = getPriceGroupingKeyFor(newPrice)
        if (previousPriceGroupingKey == newPriceGroupingKey) return
        val updatedReview = review.copy(priceGroupingKey = newPriceGroupingKey)
        if (reviewsByPriceGroupingKey[previousPriceGroupingKey] === review) {
            reviewsByPriceGroupingKey.remove(previousPriceGroupingKey)
        }
        reviewsByPriceGroupingKey[newPriceGroupingKey] = updatedReview
        for (optionToken in updatedReview.productOptionTokens) {
            reviewsByOptionToken[optionToken] = updatedReview
        }
    }

    /**
     * Returns the registered draft for opening a new review grouped with [price], creating it
     * on the first call. The draft's `auditToken` is the lookup's active audit token when one
     * exists, or null when the brand has no active audit and the draft will eventually land
     * under a yet-to-be-created audit. Subsequent calls for any price sharing the same
     * grouping return the same draft.
     */
    fun getOrRegisterDraftNewReview(price: MsrpReviewCandidatePrice): DraftNewReview {
        val priceGroupingKey = getPriceGroupingKeyFor(price)
        return draftsByPriceGroupingKey.getOrPut(priceGroupingKey) {
            DraftNewReview(
                brandToken = brandToken,
                auditToken = activeAudit?.auditToken,
                priceGroupingKey = priceGroupingKey,
            )
        }
    }

    private fun getPriceGroupingKeyFor(price: MsrpReviewCandidatePrice): ProductOptionPriceGroupingKey =
        ProductOptionPriceGroupingKey(
            productToken = price.productToken,
            faireRetailPrice = faireRetailPriceByOptionToken[price.productOptionToken],
            referenceMsrp = price.referenceMsrp,
        )

    /**
     * Compact summary of one review currently under the active audit — its token, the price
     * grouping key it currently represents, and the options already on it.
     */
    data class ExistingReview(
        val token: Token<MSRP_REVIEW_ITEM>,
        val priceGroupingKey: ProductOptionPriceGroupingKey,
        val productOptionTokens: List<Token<PRODUCT_OPTION>>,
    )

    /**
     * Registered intent to open a new review at [priceGroupingKey] for this lookup's brand.
     *
     * When [auditToken] is non-null, the new review goes under that existing audit. When
     * [auditToken] is null, the new review goes under a yet-to-be-created audit for
     * [brandToken]. The two cases are mutually exclusive within one lookup — either the brand
     * has an active audit (all drafts carry that audit's token) or it doesn't (all drafts
     * carry null).
     */
    data class DraftNewReview(
        val brandToken: Token<BRAND>,
        val auditToken: Token<MSRP_REVIEW_AUDIT>?,
        val priceGroupingKey: ProductOptionPriceGroupingKey,
    )
}
