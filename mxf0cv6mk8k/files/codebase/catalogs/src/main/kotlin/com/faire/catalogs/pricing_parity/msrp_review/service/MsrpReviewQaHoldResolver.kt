package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Decides whether a just-submitted MSRP review item's Brand Match answer and price decision should
 * route it to a targeted QA hold, clear an existing one, or leave it unchanged. Pure — takes
 * pre-extracted fields rather than the DB entity, so [MsrpReviewQaHoldRouter] owns all DB access.
 *
 * Invariant: when Brand Match is not confirmed, uncertainty holds — it never clears and never
 * passes through.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewQaHoldResolver @Inject internal constructor(
    private val outputResolver: MsrpReviewOutputResolver,
) {
    sealed interface Decision {
        object Hold : Decision
        object Clear : Decision
        object NoChange : Decision
    }

    /** The decision-relevant fields of a just-reviewed item, extracted so this resolver stays pure. */
    data class ReviewedItem(
        val token: Token<MSRP_REVIEW_ITEM>,
        val isEscalated: Boolean,
        val brandMatchConfirmed: Boolean?,
        val brandMatchReason: MsrpReviewBrandMatchReason?,
        val noMatchReason: MsrpReviewNoMatchReason?,
        val noPriceReason: MsrpReviewNoPriceReason?,
        val observedPrice: FaireMoney?,
        val observedCaseSize: Long?,
        val initialReviewBypassStatus: MsrpReviewInitialReviewBypassStatus?,
    )

    /**
     * One of an item's product options and the reference MSRP its price row carries, so the same
     * item decision can be evaluated per-option. Null [referenceMsrp] means the option's price row
     * could not be resolved, which [evaluateOption] treats as [OptionEnforcement.COULD_NOT_EVALUATE].
     */
    data class OptionPricing(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val referenceMsrp: FaireMoney?,
    )

    /** The caller's one batch-wide retail-price fetch, captured as a value rather than re-run per read. */
    sealed interface RetailPriceLookup {
        data class Available(val byOptionToken: Map<Token<PRODUCT_OPTION>, FaireMoney>) : RetailPriceLookup
        object Unavailable : RetailPriceLookup
    }

    private enum class OptionEnforcement { WILL_BE_ENFORCED, WILL_BE_INVALIDATED, COULD_NOT_EVALUATE }

    fun resolve(
        item: ReviewedItem,
        isAmazonSourced: Boolean,
        options: List<OptionPricing>,
        retailPriceLookup: RetailPriceLookup,
    ): Decision {
        if (item.isEscalated || !isAmazonSourced) return Decision.NoChange
        if (item.brandMatchConfirmed == true) return Decision.Clear

        val hasNotConfirmedReason = item.brandMatchConfirmed == false && item.brandMatchReason != null
        val enforcements = options.map { option -> evaluateOption(item, option, retailPriceLookup) }
        val reachesEnforcement = enforcements.any { it == OptionEnforcement.WILL_BE_ENFORCED }
        val definitivelyInvalidated =
            enforcements.isNotEmpty() && enforcements.all { it == OptionEnforcement.WILL_BE_INVALIDATED }

        return when {
            hasNotConfirmedReason && reachesEnforcement -> Decision.Hold
            hasNotConfirmedReason && enforcements.any { it == OptionEnforcement.COULD_NOT_EVALUATE } -> Decision.Hold
            definitivelyInvalidated -> Decision.Clear
            else -> Decision.NoChange
        }
    }

    private fun evaluateOption(
        item: ReviewedItem,
        option: OptionPricing,
        retailPriceLookup: RetailPriceLookup,
    ): OptionEnforcement {
        val referenceMsrp = option.referenceMsrp ?: return OptionEnforcement.COULD_NOT_EVALUATE
        val retailPriceByOptionToken = when (retailPriceLookup) {
            is RetailPriceLookup.Available -> retailPriceLookup.byOptionToken
            RetailPriceLookup.Unavailable -> return OptionEnforcement.COULD_NOT_EVALUATE
        }
        return try {
            // Intentionally omits brandMatchConfirmed: this asks "would this be enforced if we
            // ignored Brand Match?" so an item with a price that would otherwise be enforced still
            // gets a targeted hold instead of resolveAction short-circuiting it to MarkInvalid,
            // which would mean the hold could never fire.
            val action = outputResolver.resolveAction(
                noMatchReason = item.noMatchReason,
                noPriceReason = item.noPriceReason,
                observedPrice = item.observedPrice,
                observedCaseSize = item.observedCaseSize,
                rowReferenceMsrp = referenceMsrp,
                faireRetailPrice = retailPriceByOptionToken[option.productOptionToken],
                initialReviewBypassStatus = item.initialReviewBypassStatus,
            )
            if (action == MsrpReviewOutputResolver.Action.MarkInvalid) {
                OptionEnforcement.WILL_BE_INVALIDATED
            } else {
                OptionEnforcement.WILL_BE_ENFORCED
            }
        } catch (e: RuntimeException) {
            // resolveAction can throw on bad data (e.g. a currency mismatch); modeled as
            // COULD_NOT_EVALUATE rather than propagated, so it can never fail the submission.
            logger.warn(
                e,
                "msrp_review_qa_hold_evaluate_option_failed",
                mapOf("reviewItemToken" to item.token.id),
            )
            OptionEnforcement.COULD_NOT_EVALUATE
        }
    }
}
