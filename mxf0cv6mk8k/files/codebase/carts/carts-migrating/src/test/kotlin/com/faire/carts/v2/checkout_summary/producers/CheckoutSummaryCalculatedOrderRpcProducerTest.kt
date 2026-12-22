package com.faire.carts.v2.checkout_summary.producers

import com.faire.api.isTooManyRequests
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.OrderCalculatorRpcClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.SessionDataProvider
import com.faire.orders.InternalOrderCalculatorServiceApi
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.ProtoCalculatedOrder
import com.faire.proto.data.ProtoCheckoutBlockedStateAndBrandInputs
import com.faire.proto.data.ProtoCheckoutInstrumentData
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutSignatures
import com.faire.proto.data.ProtoCheckoutSummaryResult
import com.faire.proto.data.ProtoCheckoutUpsellDecision
import com.faire.proto.data.ProtoDutiesTaxesFees
import com.faire.proto.data.ProtoInsiderCheckoutData
import com.faire.proto.data.ProtoOrderResult
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolverTestFactory
import com.faire.retrofit.FakeCall
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import retrofit2.Response

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryCalculatedOrderRpcProducerTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val internalOrderCalculatorServiceApi = mockk<InternalOrderCalculatorServiceApi>()
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns null
    }
    private val producer = CheckoutSummaryCalculatedOrderRpcProducer(
        orderCalculatorRpcClient = OrderCalculatorRpcClient(internalOrderCalculatorServiceApi),
        checkoutSummaryOrderBodyFactory = CheckoutSummaryOrderBodyFactory(
            shippingCacheResolver = CheckoutSummaryWave2ShippingCacheResolver(
                discoverySpeedBundleH127XpResolver = DiscoverySpeedBundleH127XpResolverTestFactory.create(settings),
                sessionDataProvider = sessionDataProvider,
            ),
        ),
    )

    private val brandToken = Token.generate<BRAND>()
    private val itemTotal = moneyOf(100_00L, CurrencyUnit.USD)
    private val brandStats = BrandStats(
        brandToken = brandToken,
        brandName = "Test Brand",
        minimumAmount = moneyOf(0L, CurrencyUnit.USD),
        maximumAmount = moneyOf(1000_00L, CurrencyUnit.USD),
        availableToShipTotal = itemTotal,
        itemTotal = itemTotal,
        originalItemTotal = itemTotal,
        amountBelowMinimum = moneyOf(0L, CurrencyUnit.USD),
        amountOverMaximum = moneyOf(0L, CurrencyUnit.USD),
        brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
    )
    private val protoResult = ProtoOrderResult(
        mainOrder = ProtoCalculatedOrder(retailerToken = retailerToken.id, retailerCurrencyCode = "USD"),
        dutiesTaxesFees = ProtoDutiesTaxesFees(),
        checkoutSummary = ProtoCheckoutSummaryResult(
            blockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(),
            checkoutShippingAndBanner = ProtoCheckoutShippingAndBanner(),
            checkoutSignatures = ProtoCheckoutSignatures(),
            checkoutInstrument = ProtoCheckoutInstrumentData(),
            insiderCheckout = ProtoInsiderCheckoutData(showInsiderCheckoutUpsell = true),
            checkoutUpsellDecision = ProtoCheckoutUpsellDecision(suppressInsiderMessage = true),
        ),
    )

    @Test
    fun `returns the validated order-calculator result`() {
        every {
            internalOrderCalculatorServiceApi.calculateOrder(match { it.options?.checkoutSummary != null })
        } returns FakeCall.mock { Response.success(protoResult) }

        assertThat(produce()).isEqualTo(CheckoutSummaryRpcResultValidator.validate(protoResult))
    }

    @Test
    fun `sends the brand item totals and load strategy for the checkout upsell arbitration`() {
        every {
            internalOrderCalculatorServiceApi.calculateOrder(
                match { body ->
                    body.options?.checkoutSummary?.itemTotalByBrandToken == mapOf(brandToken.id to itemTotal) &&
                        body.options?.checkoutSummary?.loadStrategy == LoadStrategy.PRELOAD
                },
            )
        } returns FakeCall.mock { Response.success(protoResult) }

        assertThat(produce(loadStrategy = LoadStrategy.PRELOAD).upsellDecision)
            .isEqualTo(ProtoCheckoutUpsellDecision(suppressInsiderMessage = true))
    }

    @Test
    fun `throws when the RPC call is unsuccessful`() {
        stubRpcError(code = 500, body = "boom")

        assertThatThrownBy { produce() }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("500")
            .hasMessageContaining("boom")
    }

    @Test
    fun `throws too many requests when the RPC is rate limited`() {
        stubRpcError(code = 429, body = "rate limited")

        assertThatThrownBy { produce() }.isTooManyRequests("Order-calculator RPC was rate limited")
    }

    private fun stubRpcError(code: Int, body: String) {
        every {
            internalOrderCalculatorServiceApi.calculateOrder(any())
        } returns FakeCall.mock { FakeCall.buildError<ProtoOrderResult>(body, code = code) }
    }

    private fun produce(loadStrategy: LoadStrategy? = null): CheckoutSummaryRpcResult {
        return producer.produce(
            cartToken = Token.generate<CART>(),
            cartItems = listOf(),
            insiderMembershipAndBenefitsData = InsiderMembershipAndBenefitsData(
                insiderBenefitsByBrand = mapOf(),
                insiderMembershipState = Retailer.InsiderMembershipState.ACTIVE,
            ),
            shippingAddressToken = null,
            instrumentLinkToken = null,
            selectedRetailerStore = null,
            requestedShipDatesByBrandToken = mapOf(),
            promoCodes = listOf(),
            shippingMethod = null,
            selectedPaymentTerm = null,
            shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
            displayCurrency = CurrencyUnit.EUR,
            isDutiesTaxesFeesRefreshEnabled = false,
            isCheckoutInterstitial = false,
            isPerfDarkRead = false,
            recoverFromUnpaid = null,
            fromEnrollmentModal = false,
            loadStrategy = loadStrategy,
            brandStats = mapOf(brandToken to brandStats),
        )
    }
}
