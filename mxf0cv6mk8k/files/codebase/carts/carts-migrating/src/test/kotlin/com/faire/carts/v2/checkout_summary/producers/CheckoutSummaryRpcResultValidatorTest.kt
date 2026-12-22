package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.api.isIllegalArgumentException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.orders.toDomain
import com.faire.orders.toProto
import com.faire.proto.carts.CheckoutSummaryResponseV2.BlockedInstrumentAction
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.ProtoCheckoutBlockedStateAndBrandInputs
import com.faire.proto.data.ProtoCheckoutDisclaimers
import com.faire.proto.data.ProtoCheckoutInstrumentData
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutSignatures
import com.faire.proto.data.ProtoCheckoutSummaryResult
import com.faire.proto.data.ProtoCheckoutTermsAndAuthHold
import com.faire.proto.data.ProtoCheckoutUpsellDecision
import com.faire.proto.data.ProtoDutiesTaxesFees
import com.faire.proto.data.ProtoInsiderCheckoutData
import com.faire.proto.data.ProtoOrderResult
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.ValidatePromoCodeResponse
import com.faire.proto.iso3166.ISO3166Alpha3
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private val USD = CurrencyUnit.USD

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryRpcResultValidatorTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val mainOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
        retailerToken = retailerToken,
        displayCurrency = USD,
        brands = mapOf(brandToken to CalculatedBrandOrderFixture(subtotal = moneyOf(100_00L, USD))),
    ).toProto()
    private val dutiesTaxesFees = ProtoDutiesTaxesFees()
    private val blockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(isCheckoutBlocked = true)
    private val checkoutShippingAndBanner = ProtoCheckoutShippingAndBanner(
        shippingMethods = listOf(ShippingMethod(type = ShippingMethod.ShippingMethodType.STANDARD)),
    )
    private val checkoutSignatures = ProtoCheckoutSignatures(
        orderSignature = "order-sig",
        shippingCostSignature = "shipping-sig",
    )
    private val checkoutInstrument = ProtoCheckoutInstrumentData(
        blockedInstrumentAction = BlockedInstrumentAction.CHANGE,
        bankTransferPaymentEmailAddress = "payments@faire.com",
    )
    private val requiredCheckoutSummary = ProtoCheckoutSummaryResult(
        blockedStateAndBrandInputs = blockedStateAndBrandInputs,
        checkoutShippingAndBanner = checkoutShippingAndBanner,
        checkoutSignatures = checkoutSignatures,
        checkoutInstrument = checkoutInstrument,
        checkoutUpsellDecision = ProtoCheckoutUpsellDecision(suppressInsiderMessage = false),
    )
    private val validOrderResult = ProtoOrderResult(
        mainOrder = mainOrder,
        dutiesTaxesFees = dutiesTaxesFees,
        checkoutSummary = requiredCheckoutSummary,
    )

    @Test
    fun `builds the result from the RPC's blocks`() {
        val termsAndAuthHold = ProtoCheckoutTermsAndAuthHold(exceedsTermsCreditAvailable = true)
        val insiderCheckout = ProtoInsiderCheckoutData(showInsiderCheckoutUpsell = true)
        val firstDisclaimer = Disclaimer(title = "First", message = "First message")
        val secondDisclaimer = Disclaimer(title = "Second", message = "Second message")
        val appliedPromoCodeResponse = ValidatePromoCodeResponse(totalAmountCents = 9_000L)
        val upsellDecision = ProtoCheckoutUpsellDecision(
            suppressInsiderMessage = true,
            suppressedFairePayType = Disclaimer.Type.FAIRE_PAY_UPSELL,
        )

        val result = CheckoutSummaryRpcResultValidator.validate(
            validOrderResult.copy(
                checkoutSummary = requiredCheckoutSummary.copy(
                    checkoutTermsAndAuthHold = termsAndAuthHold,
                    insiderCheckout = insiderCheckout,
                    checkoutDisclaimers = ProtoCheckoutDisclaimers(
                        candidates = listOf(firstDisclaimer, secondDisclaimer),
                    ),
                    checkoutUpsellDecision = upsellDecision,
                ),
                appliedPromoCodeResponse = appliedPromoCodeResponse,
                useBankTransfer = true,
                destinationCountry = ISO3166Alpha3.CAN,
            ),
        )

        assertThat(result.calculatedOrder.retailerToken).isEqualTo(retailerToken)
        assertThat(result.calculatedOrder.brandOrdersGroups.keys).containsExactly(brandToken)
        assertThat(result.dutiesTaxesFees).isEqualTo(dutiesTaxesFees.toDomain())
        assertThat(result.termsAndAuthHold).isEqualTo(termsAndAuthHold)
        assertThat(result.insiderCheckout).isEqualTo(insiderCheckout)
        assertThat(result.disclaimerCandidates).containsExactly(firstDisclaimer, secondDisclaimer)
        assertThat(result.appliedPromoCodeResponse).isEqualTo(appliedPromoCodeResponse)
        assertThat(result.useBankTransfer).isTrue()
        assertThat(result.blockedStateAndBrandInputs).isEqualTo(blockedStateAndBrandInputs)
        assertThat(result.destinationCountry).isEqualTo(Country.CAN)
        assertThat(result.checkoutShippingAndBanner).isEqualTo(checkoutShippingAndBanner)
        assertThat(result.checkoutSignatures).isEqualTo(checkoutSignatures)
        assertThat(result.checkoutInstrument).isEqualTo(checkoutInstrument)
        assertThat(result.upsellDecision).isEqualTo(upsellDecision)
    }

    @Test
    fun `defaults the optional blocks the RPC leaves out`() {
        val result = CheckoutSummaryRpcResultValidator.validate(validOrderResult)

        assertThat(result.termsAndAuthHold).isEqualTo(ProtoCheckoutTermsAndAuthHold())
        assertThat(result.insiderCheckout).isEqualTo(ProtoInsiderCheckoutData())
        assertThat(result.disclaimerCandidates).isEmpty()
        assertThat(result.appliedPromoCodeResponse).isEqualTo(ValidatePromoCodeResponse())
        assertThat(result.useBankTransfer).isFalse()
        assertThat(result.destinationCountry).isNull()
    }

    @Test
    fun `accepts an explicit decision to suppress neither upsell`() {
        val result = CheckoutSummaryRpcResultValidator.validate(validOrderResult)

        assertThat(result.upsellDecision).isEqualTo(ProtoCheckoutUpsellDecision(suppressInsiderMessage = false))
    }

    @Test
    fun `fails when the RPC returns no main order`() {
        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(validOrderResult.copy(mainOrder = null)) }
            .isIllegalArgumentException("ProtoOrderResult.mainOrder is required")
    }

    @Test
    fun `fails when the RPC returns no duties, taxes and fees`() {
        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(validOrderResult.copy(dutiesTaxesFees = null)) }
            .isIllegalArgumentException("Order-calculator RPC returned no duties, taxes and fees")
    }

    @Test
    fun `fails when the RPC returns no checkout summary`() {
        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(validOrderResult.copy(checkoutSummary = null)) }
            .isIllegalArgumentException("ProtoOrderResult.checkoutSummary is required")
    }

    @Test
    fun `fails instead of treating a missing blocked state as an unblocked checkout`() {
        val orderResult = validOrderResult.copy(
            checkoutSummary = requiredCheckoutSummary.copy(blockedStateAndBrandInputs = null),
        )

        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(orderResult) }
            .isIllegalArgumentException("ProtoCheckoutSummaryResult.blockedStateAndBrandInputs is required")
    }

    @Test
    fun `fails instead of treating a missing shipping block as a checkout without shipping methods`() {
        val orderResult = validOrderResult.copy(
            checkoutSummary = requiredCheckoutSummary.copy(checkoutShippingAndBanner = null),
        )

        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(orderResult) }
            .isIllegalArgumentException("ProtoCheckoutSummaryResult.checkoutShippingAndBanner is required")
    }

    @Test
    fun `fails instead of treating a missing signatures block as a checkout without signatures`() {
        val orderResult = validOrderResult.copy(
            checkoutSummary = requiredCheckoutSummary.copy(checkoutSignatures = null),
        )

        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(orderResult) }
            .isIllegalArgumentException("ProtoCheckoutSummaryResult.checkoutSignatures is required")
    }

    @Test
    fun `fails instead of treating a missing instrument block as a checkout without a payment instrument`() {
        val orderResult = validOrderResult.copy(
            checkoutSummary = requiredCheckoutSummary.copy(checkoutInstrument = null),
        )

        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(orderResult) }
            .isIllegalArgumentException("ProtoCheckoutSummaryResult.checkoutInstrument is required")
    }

    @Test
    fun `fails when the RPC returns no checkout upsell decision`() {
        val orderResult = validOrderResult.copy(
            checkoutSummary = requiredCheckoutSummary.copy(checkoutUpsellDecision = null),
        )

        assertThatThrownBy { CheckoutSummaryRpcResultValidator.validate(orderResult) }
            .isIllegalArgumentException("ProtoCheckoutSummaryResult.checkoutUpsellDecision is required")
    }
}
