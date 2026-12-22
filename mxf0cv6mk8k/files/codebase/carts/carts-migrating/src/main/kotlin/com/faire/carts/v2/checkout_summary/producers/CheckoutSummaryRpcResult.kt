package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.orders.CalculatedOrder
import com.faire.orders.CartDutiesTaxesFees
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.ProtoCheckoutBlockedStateAndBrandInputs
import com.faire.proto.data.ProtoCheckoutInstrumentData
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutSignatures
import com.faire.proto.data.ProtoCheckoutTermsAndAuthHold
import com.faire.proto.data.ProtoCheckoutUpsellDecision
import com.faire.proto.data.ProtoInsiderCheckoutData
import com.faire.proto.data.ValidatePromoCodeResponse

/**
 * The order-calculator result for a checkout summary, built by [CheckoutSummaryRpcResultValidator] so the blocks the
 * checkout summary requires are checked once, at the RPC boundary.
 *
 * @property disclaimerCandidates in monolith checkout order, before [upsellDecision]'s Faire Pay suppression.
 * @property upsellDecision the upsell arbiter's suppressions, which the caller applies to [disclaimerCandidates] and
 * the Insider message.
 */
data class CheckoutSummaryRpcResult(
    val calculatedOrder: CalculatedOrder,
    val dutiesTaxesFees: CartDutiesTaxesFees,
    val termsAndAuthHold: ProtoCheckoutTermsAndAuthHold,
    val insiderCheckout: ProtoInsiderCheckoutData,
    val disclaimerCandidates: List<Disclaimer>,
    val appliedPromoCodeResponse: ValidatePromoCodeResponse,
    val useBankTransfer: Boolean,
    val blockedStateAndBrandInputs: ProtoCheckoutBlockedStateAndBrandInputs,
    val destinationCountry: Country?,
    val checkoutShippingAndBanner: ProtoCheckoutShippingAndBanner,
    val checkoutSignatures: ProtoCheckoutSignatures,
    val checkoutInstrument: ProtoCheckoutInstrumentData,
    val upsellDecision: ProtoCheckoutUpsellDecision,
)
