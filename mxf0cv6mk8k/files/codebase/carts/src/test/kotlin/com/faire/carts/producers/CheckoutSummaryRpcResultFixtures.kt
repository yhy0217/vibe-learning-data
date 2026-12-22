package com.faire.carts.producers

import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcResult
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedOrderTestFixtures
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
import org.joda.money.CurrencyUnit

internal object CheckoutSummaryRpcResultFixtures {
    fun rpcResult(
        calculatedOrder: CalculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = Token.generate<RETAILER>(),
            displayCurrency = CurrencyUnit.USD,
            brands = mapOf(),
        ),
        termsAndAuthHold: ProtoCheckoutTermsAndAuthHold = ProtoCheckoutTermsAndAuthHold(),
        insiderCheckout: ProtoInsiderCheckoutData = ProtoInsiderCheckoutData(),
        blockedStateAndBrandInputs: ProtoCheckoutBlockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(),
        checkoutSignatures: ProtoCheckoutSignatures = ProtoCheckoutSignatures(),
        checkoutInstrument: ProtoCheckoutInstrumentData = ProtoCheckoutInstrumentData(),
        disclaimerCandidates: List<Disclaimer> = listOf(),
        upsellDecision: ProtoCheckoutUpsellDecision = ProtoCheckoutUpsellDecision(),
    ): CheckoutSummaryRpcResult = CheckoutSummaryRpcResult(
        calculatedOrder = calculatedOrder,
        dutiesTaxesFees = CartDutiesTaxesFees(
            estimatedByBrand = mapOf(),
            upfrontDtfBrandTokens = setOf(),
            ddpCoveredDutiesBrandTokens = setOf(),
            upfrontDtfByBrand = mapOf(),
        ),
        termsAndAuthHold = termsAndAuthHold,
        insiderCheckout = insiderCheckout,
        disclaimerCandidates = disclaimerCandidates,
        appliedPromoCodeResponse = ValidatePromoCodeResponse(),
        useBankTransfer = false,
        blockedStateAndBrandInputs = blockedStateAndBrandInputs,
        destinationCountry = null,
        checkoutShippingAndBanner = ProtoCheckoutShippingAndBanner(),
        checkoutSignatures = checkoutSignatures,
        checkoutInstrument = checkoutInstrument,
        upsellDecision = upsellDecision,
    )
}
