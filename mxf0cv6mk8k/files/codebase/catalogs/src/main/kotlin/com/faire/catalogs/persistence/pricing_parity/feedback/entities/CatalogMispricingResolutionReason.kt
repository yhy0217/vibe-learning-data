package com.faire.catalogs.persistence.pricing_parity.feedback.entities
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason

enum class CatalogMispricingResolutionReason {
    // Brand user wants to have different MSRP on Faire
    DONT_WANT_MSRP_TO_MATCH_WEBSITE,
    // Brand user think the detected price is not accurate
    DETECTED_WEBSITE_PRICES_NOT_ACCURATE,
    // Brand user has no time to review the price and take action
    NO_TIME_TO_REVIEW,
    OTHER,
    // Brand user finds price alerts useful and does not want to change pricing
    MISPRICING_PRICE_ALERTS_USEFUL,
    // Brand user will address mispricing later
    MISPRICING_WILL_DO_LATER,
    // Brand will change prices on their website to align
    WILL_CHANGE_ON_WEBSITE,
    // Brand indicates products on Faire do not match what is on their website
    PRODUCTS_DONT_MATCH_WEBSITE,
    // Brand intentionally uses a different pricing strategy on Faire than on their website
    DIFFERENT_PRICING_STRATEGY_ON_FAIRE,
    // Brand indicates the detected price is a wholesale price
    DETECTED_PRICE_IS_WHOLESALE,
    // Brand indicates the detected price is a promotional price
    DETECTED_PRICE_IS_PROMOTIONAL,
    ;

    /** Maps this reason to the corresponding proto enum value for client-facing responses. */
    fun toMispricingFeedbackReason(): MispricingFeedbackReason = when (this) {
        DONT_WANT_MSRP_TO_MATCH_WEBSITE -> MispricingFeedbackReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE
        DETECTED_WEBSITE_PRICES_NOT_ACCURATE -> MispricingFeedbackReason.REFERENCE_PRICES_NOT_ACCURATE
        NO_TIME_TO_REVIEW -> MispricingFeedbackReason.NO_TIME_TO_REVIEW
        OTHER -> MispricingFeedbackReason.MISPRICING_FEEDBACK_REASON_OTHER
        MISPRICING_PRICE_ALERTS_USEFUL -> MispricingFeedbackReason.MISPRICING_PRICE_ALERTS_USEFUL
        MISPRICING_WILL_DO_LATER -> MispricingFeedbackReason.MISPRICING_WILL_DO_LATER
        WILL_CHANGE_ON_WEBSITE -> MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE
        PRODUCTS_DONT_MATCH_WEBSITE -> MispricingFeedbackReason.PRODUCTS_DONT_MATCH_WEBSITE
        DIFFERENT_PRICING_STRATEGY_ON_FAIRE -> MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE
        DETECTED_PRICE_IS_WHOLESALE -> MispricingFeedbackReason.DETECTED_PRICE_IS_WHOLESALE
        DETECTED_PRICE_IS_PROMOTIONAL -> MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL
    }

    companion object {
        fun from(reason: MispricingFeedbackReason): CatalogMispricingResolutionReason? = when (reason) {
            MispricingFeedbackReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE -> DONT_WANT_MSRP_TO_MATCH_WEBSITE
            MispricingFeedbackReason.REFERENCE_PRICES_NOT_ACCURATE -> DETECTED_WEBSITE_PRICES_NOT_ACCURATE
            MispricingFeedbackReason.NO_TIME_TO_REVIEW -> NO_TIME_TO_REVIEW
            MispricingFeedbackReason.MISPRICING_FEEDBACK_REASON_OTHER -> OTHER
            MispricingFeedbackReason.MISPRICING_PRICE_ALERTS_USEFUL -> MISPRICING_PRICE_ALERTS_USEFUL
            MispricingFeedbackReason.MISPRICING_WILL_DO_LATER -> MISPRICING_WILL_DO_LATER
            MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE -> WILL_CHANGE_ON_WEBSITE
            MispricingFeedbackReason.PRODUCTS_DONT_MATCH_WEBSITE -> PRODUCTS_DONT_MATCH_WEBSITE
            MispricingFeedbackReason.DIFFERENT_PRICING_STRATEGY_ON_FAIRE -> DIFFERENT_PRICING_STRATEGY_ON_FAIRE
            MispricingFeedbackReason.DETECTED_PRICE_IS_WHOLESALE -> DETECTED_PRICE_IS_WHOLESALE
            MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL -> DETECTED_PRICE_IS_PROMOTIONAL
            MispricingFeedbackReason.MISPRICING_FEEDBACK_REASON_UNKNOWN -> null
        }
    }
}
