package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.catalogs.pricing_parity.mispricing.service.EgregiousMsrpOverpricingChecker.isFaireRetailPriceEgregious
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Decision logic for MSRP review output writeback: given a reviewed item's verdict and a
 * source row's reference price, determines what action to take on that row.
 *
 * A final `brandMatchConfirmed == false` (Brand Match = No: the reviewed seller is not the Faire
 * brand) overrides everything else, including the initial-review bypass status — the row is
 * always invalidated and no corrected price is ever inserted, since a price observed from a
 * non-brand seller carries no useful price signal. Brand match is only ever non-null when a human
 * set it (initial review, QA, or a senior/ops edit), including on an auto-verified item, so a
 * human's No must override an earlier auto verdict. `null` (unanswered) and `true` (confirmed)
 * behave exactly as before this field existed.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewOutputResolver @Inject constructor(
    private val resolutionHelper: ProductUniverseProductOptionPriceResolutionHelper,
) {
    sealed interface Action {
        object MarkPending : Action

        object MarkInvalid : Action

        data class InvalidateAndInsertCorrected(val observedPrice: FaireMoney, val isEgregious: Boolean) : Action
    }

    fun resolveAction(
        noMatchReason: MsrpReviewNoMatchReason?,
        noPriceReason: MsrpReviewNoPriceReason?,
        observedPrice: FaireMoney?,
        observedCaseSize: Long?,
        rowReferenceMsrp: FaireMoney,
        faireRetailPrice: FaireMoney?,
        initialReviewBypassStatus: MsrpReviewInitialReviewBypassStatus? = null,
        brandMatchConfirmed: Boolean? = null,
    ): Action {
        if (brandMatchConfirmed == false) return Action.MarkInvalid

        when (initialReviewBypassStatus) {
            MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED -> return Action.MarkPending
            MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED -> return Action.MarkInvalid
            null -> Unit
        }

        val reviewedUnitPrice = MsrpReviewUnitPriceCalculator.toUnitPrice(observedPrice, observedCaseSize)
        return when {
            noMatchReason != null -> Action.MarkInvalid
            noPriceReason != null -> Action.MarkInvalid
            reviewedUnitPrice == null -> error("reviewed MSRP item has no decision")
            reviewedUnitPrice == rowReferenceMsrp -> Action.MarkPending
            faireRetailPrice == null -> Action.MarkInvalid
            else -> {
                requireMatchingCurrency(faireRetailPrice, reviewedUnitPrice)
                val retailCents = checkNotNull(faireRetailPrice.amountCents)
                val observedCents = checkNotNull(reviewedUnitPrice.amountCents)
                if (resolutionHelper.isResolved(retailCents, observedCents, ProductUniverseProductOptionPriceIssueType.OVERPRICED)) {
                    Action.MarkInvalid
                } else {
                    Action.InvalidateAndInsertCorrected(
                        observedPrice = reviewedUnitPrice,
                        isEgregious = isFaireRetailPriceEgregious(retailCents, observedCents),
                    )
                }
            }
        }
    }

    private fun requireMatchingCurrency(faireRetailPrice: FaireMoney, observedPrice: FaireMoney) {
        require(faireRetailPrice.currency == observedPrice.currency) {
            "Currency mismatch between retail price (${faireRetailPrice.currency}) and observed MSRP (${observedPrice.currency})"
        }
    }

    fun resolveReviewStatus(
        noMatchReason: MsrpReviewNoMatchReason?,
        noPriceReason: MsrpReviewNoPriceReason?,
        observedPrice: FaireMoney?,
        observedCaseSize: Long?,
        rowReferenceMsrp: FaireMoney,
        qaReviewCompleted: Boolean,
        initialReviewBypassStatus: MsrpReviewInitialReviewBypassStatus? = null,
        brandMatchConfirmed: Boolean? = null,
    ): ProductUniverseProductOptionPriceReviewStatus {
        if (brandMatchConfirmed == false) {
            return if (qaReviewCompleted) {
                ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED
            } else {
                ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED
            }
        }

        when (initialReviewBypassStatus) {
            MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED ->
                return ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_VERIFIED
            MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED ->
                return ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_REJECTED
            null -> Unit
        }

        val reviewedUnitPrice = MsrpReviewUnitPriceCalculator.toUnitPrice(observedPrice, observedCaseSize)
        val verified = noMatchReason == null && noPriceReason == null &&
            reviewedUnitPrice != null && reviewedUnitPrice == rowReferenceMsrp
        return when {
            qaReviewCompleted && verified -> ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED
            qaReviewCompleted && !verified -> ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED
            !qaReviewCompleted && verified -> ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_VERIFIED
            else -> ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED
        }
    }
}
