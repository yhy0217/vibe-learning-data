package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.toDomain
import com.faire.proto.data.ProtoCheckoutTermsAndAuthHold
import com.faire.proto.data.ProtoInsiderCheckoutData
import com.faire.proto.data.ProtoOrderResult
import com.faire.proto.data.ValidatePromoCodeResponse

private val logger = Logger.getLogger(ProductArea.CHECKOUT)

/**
 * Fails on a missing required block rather than letting it read as an empty checkout; optional blocks default to
 * empty with a warning.
 */
internal object CheckoutSummaryRpcResultValidator {
    fun validate(orderResult: ProtoOrderResult): CheckoutSummaryRpcResult {
        val checkoutSummary = requireNotNull(orderResult.checkoutSummary) {
            "ProtoOrderResult.checkoutSummary is required"
        }
        return CheckoutSummaryRpcResult(
            calculatedOrder = requireNotNull(orderResult.mainOrder) { "ProtoOrderResult.mainOrder is required" }
                .toDomain(),
            dutiesTaxesFees = requireNotNull(orderResult.dutiesTaxesFees) {
                "Order-calculator RPC returned no duties, taxes and fees"
            }.toDomain(),
            termsAndAuthHold = checkoutSummary.checkoutTermsAndAuthHold.orDefault(
                default = ProtoCheckoutTermsAndAuthHold(),
                missingWarning = "Order-calculator RPC returned no terms and auth hold data; defaulting to none",
            ),
            insiderCheckout = checkoutSummary.insiderCheckout.orDefault(
                default = ProtoInsiderCheckoutData(),
                missingWarning = "Order-calculator RPC returned no Insider checkout data; " +
                    "defaulting to no upsell or message",
            ),
            disclaimerCandidates = checkoutSummary.checkoutDisclaimers?.candidates.orDefault(
                default = listOf(),
                missingWarning = "Order-calculator RPC returned no checkout disclaimers; defaulting to none",
            ),
            appliedPromoCodeResponse = orderResult.appliedPromoCodeResponse.orDefault(
                default = ValidatePromoCodeResponse(),
                missingWarning = "Order-calculator RPC returned no applied promo code response; " +
                    "defaulting to no promos applied",
            ),
            useBankTransfer = orderResult.useBankTransfer == true,
            blockedStateAndBrandInputs = requireNotNull(checkoutSummary.blockedStateAndBrandInputs) {
                "ProtoCheckoutSummaryResult.blockedStateAndBrandInputs is required"
            },
            destinationCountry = orderResult.destinationCountry?.let { Country.fromIsoCode(it) },
            checkoutShippingAndBanner = requireNotNull(checkoutSummary.checkoutShippingAndBanner) {
                "ProtoCheckoutSummaryResult.checkoutShippingAndBanner is required"
            },
            checkoutSignatures = requireNotNull(checkoutSummary.checkoutSignatures) {
                "ProtoCheckoutSummaryResult.checkoutSignatures is required"
            },
            checkoutInstrument = requireNotNull(checkoutSummary.checkoutInstrument) {
                "ProtoCheckoutSummaryResult.checkoutInstrument is required"
            },
            upsellDecision = requireNotNull(checkoutSummary.checkoutUpsellDecision) {
                "ProtoCheckoutSummaryResult.checkoutUpsellDecision is required"
            },
        )
    }

    private fun <T> T?.orDefault(default: T, missingWarning: String): T {
        if (this != null) return this
        logger.warn(missingWarning)
        return default
    }
}
