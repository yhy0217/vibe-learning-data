package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries.ReviewedItemOptionWithPrices
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewUnitPriceCalculator.toUnitPrice
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.proto.data.FaireMoney

/**
 * Decides whether a reviewed MSRP item confirms the reference price recorded on a source
 * product-universe price row.
 *
 * A final `brandMatchConfirmed == false` always yields [ReferencePriceMatchResult.NoMatch] with
 * [ReferencePriceMatchResult.Reason.BRAND_NOT_CONFIRMED], regardless of the observed price: this
 * feeds the auto-verify sampling used by [MsrpAuditAdvancementOutcomeResolver], and a Brand
 * Match = No item must never count as a sampled match.
 */
internal object MsrpReviewReferencePriceMatchChecker {
    sealed interface ReferencePriceMatchResult {
        data object Match : ReferencePriceMatchResult

        data class NoMatch(val reason: Reason) : ReferencePriceMatchResult

        enum class Reason { BRAND_NOT_CONFIRMED, REVIEWED_PRICE_NOT_AVAILABLE, REVIEW_EMPTY, PRICES_DIFFER }
    }

    data class BatchReferencePriceMatchEntry(
        val reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        val productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val referencePriceMatch: ReferencePriceMatchResult,
    )

    fun compareReviewPriceWithReferencePrice(
        reviewNoMatchReason: MsrpReviewNoMatchReason?,
        reviewNoPriceReason: MsrpReviewNoPriceReason?,
        reviewPrice: FaireMoney?,
        reviewCaseSize: Long?,
        referenceMsrp: FaireMoney,
        brandMatchConfirmed: Boolean? = null,
    ): ReferencePriceMatchResult {
        val unitPrice = toUnitPrice(reviewPrice, reviewCaseSize)
        return when {
            brandMatchConfirmed == false ->
                ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.BRAND_NOT_CONFIRMED)
            reviewNoMatchReason != null ->
                ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.REVIEWED_PRICE_NOT_AVAILABLE)
            reviewNoPriceReason != null ->
                ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.REVIEWED_PRICE_NOT_AVAILABLE)
            unitPrice == null ->
                ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.REVIEW_EMPTY)
            unitPrice == referenceMsrp -> ReferencePriceMatchResult.Match
            else -> ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.PRICES_DIFFER)
        }
    }

    /**
     * Classifies each required-review item against its source product-universe price row, deduping
     * to one verdict per review item since every option within an item shares the same observed
     * price and reference MSRP.
     */
    fun batchCompareReviewPricesWithReferencePrices(
        reviewedOptions: List<ReviewedItemOptionWithPrices>,
        referenceMsrpByPriceToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, FaireMoney>,
    ): List<BatchReferencePriceMatchEntry> {
        if (reviewedOptions.isEmpty()) return listOf()

        val classificationByReviewItem = mutableMapOf<Token<MSRP_REVIEW_ITEM>, BatchReferencePriceMatchEntry>()
        for (option in reviewedOptions) {
            if (classificationByReviewItem.containsKey(option.reviewItemToken)) continue
            val referenceMsrp = referenceMsrpByPriceToken[option.productUniversePriceToken] ?: continue
            classificationByReviewItem[option.reviewItemToken] = BatchReferencePriceMatchEntry(
                reviewItemToken = option.reviewItemToken,
                productUniversePriceToken = option.productUniversePriceToken,
                referencePriceMatch = compareReviewPriceWithReferencePrice(
                    reviewNoMatchReason = option.noMatchReason,
                    reviewNoPriceReason = option.noPriceReason,
                    reviewPrice = option.observedPrice,
                    reviewCaseSize = option.observedCaseSize,
                    referenceMsrp = referenceMsrp,
                    brandMatchConfirmed = option.brandMatchConfirmed,
                ),
            )
        }
        return classificationByReviewItem.values.toList()
    }
}
