package com.faire.carts.producers

import com.faire.carts.InsiderCheckoutMessage
import com.faire.carts.InsiderMessageKind
import com.faire.carts.v2.checkout_summary.producers.ConfettiData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.CheckoutSummaryResponseV2.BlockedInstrumentAction
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData
import com.faire.proto.carts.CheckoutSummaryResponseV2.CheckoutBlockedBanner
import com.faire.proto.carts.GuaranteedShippingCostBreakdown
import com.faire.proto.data.CartItem
import com.faire.proto.data.ConfettiDetail
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InstrumentLink
import com.faire.proto.data.ProtoCheckoutBlockedStateAndBrandInputs
import com.faire.proto.data.ProtoCheckoutInstrumentData
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutSignatures
import com.faire.proto.data.ProtoCheckoutUpsellDecision
import com.faire.proto.data.ProtoInsiderCheckoutData
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingMethod
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private val USD = CurrencyUnit.USD
private val EXPECTED_CART_SUMMARY = CartSummaryResponseV2.CartSummary(disclaimer = "expected")

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryResponseProducerTest {
    private val cartSummaryBuilder = mockk<CheckoutSummaryCartSummaryBuilder> {
        every {
            build(
                retailer = any(),
                displayCurrency = any(),
                calculatedOrder = any(),
                shippingMethod = any(),
                shippingAndBanner = any(),
                minimumAmountByBrandToken = any(),
                showInsiderCheckoutUpsell = any(),
                estimatedDutiesAndTaxesForBrand = any(),
                totalBrokerageFees = any(),
                upfrontDtfBrandTokens = any(),
                ddpCoveredDutiesBrandTokens = any(),
                destinationCountry = any(),
                isDutiesTaxesFeesRefreshEnabled = any(),
                useBrandTotalLabel = any(),
            )
        } returns CartSummaryResponseV2.CartSummary()
    }
    private val producer = CheckoutSummaryResponseProducer(checkoutSummaryCartSummaryBuilder = cartSummaryBuilder)

    private val firstBrandToken = Token.generate<BRAND>()
    private val secondBrandToken = Token.generate<BRAND>()
    private val fairePayUpsellDisclaimer = Disclaimer(type = Disclaimer.Type.FAIRE_PAY_UPSELL, title = "Faire Pay")
    private val insiderDisclaimer = Disclaimer(type = Disclaimer.Type.INSIDER, title = "Insider")
    private val insiderCheckoutMessage = InsiderCheckoutMessage(
        message = InformationMessage(type = InformationMessage.Type.INSIDER_UPSELL),
        kind = InsiderMessageKind.ENROLLMENT_UPSELL,
    )

    @Test
    fun `passes the brokerage fees summed over the calculated order's brands to the cart summary`() {
        stubCartSummary(totalBrokerageFees = moneyOf(12_00L, USD))

        val response = produce(
            brokerageFeesByBrand = mapOf(
                firstBrandToken to moneyOf(12_00L, USD),
                Token.generate<BRAND>() to moneyOf(99_00L, USD),
            ),
        )

        assertThat(response.cartSummary).isEqualTo(EXPECTED_CART_SUMMARY)
    }

    @Test
    fun `defaults the brokerage total to zero in the display currency`() {
        stubCartSummary(totalBrokerageFees = moneyOf(0L, USD))

        val response = produce(brokerageFeesByBrand = mapOf())

        assertThat(response.cartSummary).isEqualTo(EXPECTED_CART_SUMMARY)
    }

    @Test
    fun `uses the brand total label when every eligible cart item is from one brand`() {
        stubCartSummary(useBrandTotalLabel = true)

        val response = produce(eligibleCartItems = listOf(cartItem(firstBrandToken), cartItem(firstBrandToken)))

        assertThat(response.cartSummary).isEqualTo(EXPECTED_CART_SUMMARY)
    }

    @Test
    fun `does not use the brand total label when eligible cart items span several brands`() {
        stubCartSummary(useBrandTotalLabel = false)

        val response = produce(eligibleCartItems = listOf(cartItem(firstBrandToken), cartItem(secondBrandToken)))

        assertThat(response.cartSummary).isEqualTo(EXPECTED_CART_SUMMARY)
    }

    @Test
    fun `shows the Insider checkout upsell in the cart summary when the RPC asks for it`() {
        stubCartSummary(showInsiderCheckoutUpsell = true)

        val response = produce(insiderCheckout = ProtoInsiderCheckoutData(showInsiderCheckoutUpsell = true))

        assertThat(response.cartSummary).isEqualTo(EXPECTED_CART_SUMMARY)
    }

    @Test
    fun `hides the Insider checkout upsell in the cart summary when the RPC leaves it unset`() {
        stubCartSummary(showInsiderCheckoutUpsell = false)

        val response = produce(insiderCheckout = ProtoInsiderCheckoutData(showInsiderCheckoutUpsell = null))

        assertThat(response.cartSummary).isEqualTo(EXPECTED_CART_SUMMARY)
    }

    @Test
    fun `assembles the cart summary, brand data, shipping and confetti fields`() {
        val brandsCheckoutData = mapOf(
            secondBrandToken.id to BrandCheckoutData(brandToken = secondBrandToken.id),
            firstBrandToken.id to BrandCheckoutData(brandToken = firstBrandToken.id),
        )
        val shippingMethods = listOf(ShippingMethod(type = ShippingMethod.ShippingMethodType.STANDARD))
        val estimate = ShippingCostEstimate(expectedCost = moneyOf(10_00L, USD))
        val breakdown = GuaranteedShippingCostBreakdown()
        val confettiDetail = ConfettiDetail("Welcome to Insider")

        val response = produce(
            brandsCheckoutData = brandsCheckoutData,
            checkoutSummaryShipping = CheckoutSummaryShipping(
                shippingMethods = shippingMethods,
                shippingCostEstimate = estimate,
                guaranteedShippingCostBreakdown = breakdown,
            ),
            confettiData = ConfettiData(showConfettiAnimation = true, confettiDetail = confettiDetail),
        )

        assertThat(response.cartSummary).isEqualTo(CartSummaryResponseV2.CartSummary())
        assertThat(response.brandsCheckoutData).isEqualTo(brandsCheckoutData)
        assertThat(response.brandsCheckoutOrder).containsExactly(secondBrandToken.id, firstBrandToken.id)
        assertThat(response.shippingMethods).isEqualTo(shippingMethods)
        assertThat(response.shippingCostEstimate).isEqualTo(estimate)
        assertThat(response.guaranteedShippingCostBreakdown).isEqualTo(breakdown)
        assertThat(response.showConfettiAnimation).isTrue()
        assertThat(response.checkoutSummaryConfettiDetail).isEqualTo(confettiDetail)
    }

    @Test
    fun `returns the blocked banner when checkout is blocked`() {
        val banner = CheckoutBlockedBanner(reason = CheckoutBlockedBanner.Reason.INVOICE)

        val response = produce(
            blockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(
                isCheckoutBlocked = true,
                checkoutBlockedBanner = banner,
            ),
        )

        assertThat(response.isCheckoutBlocked).isTrue()
        assertThat(response.checkoutBlockedBanner).isEqualTo(banner)
    }

    @Test
    fun `drops the blocked banner when checkout is not blocked`() {
        val response = produce(
            blockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(
                isCheckoutBlocked = false,
                checkoutBlockedBanner = CheckoutBlockedBanner(reason = CheckoutBlockedBanner.Reason.INVOICE),
            ),
        )

        assertThat(response.isCheckoutBlocked).isFalse()
        assertThat(response.checkoutBlockedBanner).isNull()
    }

    @Test
    fun `returns the RPC signatures and instrument fields`() {
        val instrumentLink = InstrumentLink(token = "il_1")
        val alternativeInstrumentLink = InstrumentLink(token = "il_2")
        val paymentInformationDisclaimer = Disclaimer(message = "Use a different card")

        val response = produce(
            checkoutSignatures = ProtoCheckoutSignatures(
                orderSignature = "order-sig",
                shippingCostSignature = "shipping-sig",
            ),
            checkoutInstrument = ProtoCheckoutInstrumentData(
                instrumentLink = instrumentLink,
                alternativeInstrumentLink = alternativeInstrumentLink,
                blockedInstrumentAction = BlockedInstrumentAction.AUTOMATICALLY_SWAP,
                paymentInformationDisclaimers = listOf(paymentInformationDisclaimer),
                bankTransferPaymentEmailAddress = "payments@faire.com",
            ),
        )

        assertThat(response.orderSignature).isEqualTo("order-sig")
        assertThat(response.shippingCostSignature).isEqualTo("shipping-sig")
        assertThat(response.instrumentLink).isEqualTo(instrumentLink)
        assertThat(response.alternativeInstrumentLink).isEqualTo(alternativeInstrumentLink)
        assertThat(response.blockedInstrumentAction).isEqualTo(BlockedInstrumentAction.AUTOMATICALLY_SWAP)
        assertThat(response.paymentInformationDisclaimers).containsExactly(paymentInformationDisclaimer)
        assertThat(response.bankTransferPaymentEmailAddress).isEqualTo("payments@faire.com")
    }

    @Test
    fun `returns the Insider message and every disclaimer when the RPC suppresses nothing`() {
        val response = produce(
            disclaimerCandidates = listOf(fairePayUpsellDisclaimer, insiderDisclaimer),
            insiderCheckoutMessage = insiderCheckoutMessage,
            upsellDecision = ProtoCheckoutUpsellDecision(suppressInsiderMessage = false),
        )

        assertThat(response.insiderInformationMessage).isEqualTo(insiderCheckoutMessage.message)
        assertThat(response.checkoutDisclaimers).containsExactly(fairePayUpsellDisclaimer, insiderDisclaimer)
    }

    @Test
    fun `drops the Insider message when the RPC suppresses it`() {
        val response = produce(
            disclaimerCandidates = listOf(fairePayUpsellDisclaimer),
            insiderCheckoutMessage = insiderCheckoutMessage,
            upsellDecision = ProtoCheckoutUpsellDecision(suppressInsiderMessage = true),
        )

        assertThat(response.insiderInformationMessage).isNull()
        assertThat(response.checkoutDisclaimers).containsExactly(fairePayUpsellDisclaimer)
    }

    @Test
    fun `drops the Faire Pay disclaimer of the type the RPC suppresses`() {
        val response = produce(
            disclaimerCandidates = listOf(fairePayUpsellDisclaimer, insiderDisclaimer),
            insiderCheckoutMessage = insiderCheckoutMessage,
            upsellDecision = ProtoCheckoutUpsellDecision(
                suppressInsiderMessage = false,
                suppressedFairePayType = Disclaimer.Type.FAIRE_PAY_UPSELL,
            ),
        )

        assertThat(response.insiderInformationMessage).isEqualTo(insiderCheckoutMessage.message)
        assertThat(response.checkoutDisclaimers).containsExactly(insiderDisclaimer)
    }

    private fun stubCartSummary(
        totalBrokerageFees: FaireMoney? = null,
        useBrandTotalLabel: Boolean? = null,
        showInsiderCheckoutUpsell: Boolean? = null,
    ) {
        every {
            cartSummaryBuilder.build(
                retailer = any(),
                displayCurrency = any(),
                calculatedOrder = any(),
                shippingMethod = any(),
                shippingAndBanner = any(),
                minimumAmountByBrandToken = any(),
                showInsiderCheckoutUpsell = showInsiderCheckoutUpsell?.let { eq(it) } ?: any(),
                estimatedDutiesAndTaxesForBrand = any(),
                totalBrokerageFees = totalBrokerageFees?.let { eq(it) } ?: any(),
                upfrontDtfBrandTokens = any(),
                ddpCoveredDutiesBrandTokens = any(),
                destinationCountry = any(),
                isDutiesTaxesFeesRefreshEnabled = any(),
                useBrandTotalLabel = useBrandTotalLabel?.let { eq(it) } ?: any(),
            )
        } returns EXPECTED_CART_SUMMARY
    }

    private fun produce(
        brokerageFeesByBrand: Map<Token<BRAND>, FaireMoney> = mapOf(),
        brandsCheckoutData: Map<String, BrandCheckoutData> = mapOf(),
        checkoutSummaryShipping: CheckoutSummaryShipping = CheckoutSummaryShipping(
            shippingMethods = listOf(),
            shippingCostEstimate = null,
            guaranteedShippingCostBreakdown = GuaranteedShippingCostBreakdown(),
        ),
        confettiData: ConfettiData = ConfettiData(showConfettiAnimation = false, confettiDetail = null),
        blockedStateAndBrandInputs: ProtoCheckoutBlockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(),
        checkoutSignatures: ProtoCheckoutSignatures = ProtoCheckoutSignatures(),
        checkoutInstrument: ProtoCheckoutInstrumentData = ProtoCheckoutInstrumentData(),
        eligibleCartItems: List<CartItem> = listOf(),
        insiderCheckout: ProtoInsiderCheckoutData = ProtoInsiderCheckoutData(),
        disclaimerCandidates: List<Disclaimer> = listOf(),
        upsellDecision: ProtoCheckoutUpsellDecision = ProtoCheckoutUpsellDecision(),
        insiderCheckoutMessage: InsiderCheckoutMessage? = null,
    ): CheckoutSummaryResponseV2 = producer.produce(
        cartToken = Token.generate<CART>(),
        rpcResult = CheckoutSummaryRpcResultFixtures.rpcResult(
            insiderCheckout = insiderCheckout,
            blockedStateAndBrandInputs = blockedStateAndBrandInputs,
            checkoutSignatures = checkoutSignatures,
            checkoutInstrument = checkoutInstrument,
            disclaimerCandidates = disclaimerCandidates,
            upsellDecision = upsellDecision,
        ),
        retailer = Retailer(currency = USD.code),
        displayCurrency = USD,
        calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = Token.generate<RETAILER>(),
            displayCurrency = USD,
            brands = listOf(firstBrandToken, secondBrandToken)
                .associateWith { CalculatedBrandOrderFixture(subtotal = moneyOf(100_00L, USD)) },
        ),
        shippingMethod = null,
        shippingAndBanner = ProtoCheckoutShippingAndBanner(),
        checkoutSummaryShipping = checkoutSummaryShipping,
        brandsCheckoutData = brandsCheckoutData,
        minimumAmountByBrandToken = mapOf(),
        estimatedDutiesAndTaxesForBrand = mapOf(),
        brokerageFeesByBrand = brokerageFeesByBrand,
        upfrontDtfBrandTokens = setOf(),
        ddpCoveredDutiesBrandTokens = setOf(),
        destinationCountry = null,
        isDutiesTaxesFeesRefreshEnabled = true,
        confettiData = confettiData,
        insiderCheckoutMessage = insiderCheckoutMessage,
        zeroOrderMessage = null,
        zeroOrderBanner = null,
        eligibleCartItems = eligibleCartItems,
    )

    private fun cartItem(brandToken: Token<BRAND>): CartItem = CartItem(
        token = Token.generate<CART_ITEM>().id,
        brandToken = brandToken.id,
    )
}
