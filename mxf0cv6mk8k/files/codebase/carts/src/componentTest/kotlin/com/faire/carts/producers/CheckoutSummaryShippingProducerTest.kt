package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.StringTranslator
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.proto.carts.GuaranteedShippingCostBreakdown
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutShippingAndBanner.LightweightShippingDisclaimerType
import com.faire.proto.data.ShippingMethod
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val USD = CurrencyUnit.USD

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class CheckoutSummaryShippingProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<MoneyChanger>().toInstance(FakeMoneyChanger())
            bind<StringTranslator>().toInstance(FakeEnglishStringTranslator())
            bind<DateFormatter>().toInstance(NoopDateFormatter())
        }
    }

    @Inject
    private lateinit var producer: CheckoutSummaryShippingProducer

    private val brandToken = Token.generate<BRAND>()
    private val calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
        retailerToken = Token.generate<RETAILER>(),
        displayCurrency = USD,
        brands = mapOf(
            brandToken to CalculatedBrandOrderFixture(
                subtotal = moneyOf(100_00L, USD),
                shippingCost = moneyOf(10_00L, USD),
            ),
        ),
    )
    private val shippingMethod = ShippingMethod(type = ShippingMethod.ShippingMethodType.STANDARD)

    @ParameterizedTest
    @EnumSource(LightweightShippingDisclaimerType::class)
    fun `uses the RPC shipping methods and estimates the cost only for the disclaimer with a CTA`(
        disclaimerType: LightweightShippingDisclaimerType,
    ) {
        val shippingMethods = listOf(shippingMethod)

        val result = producer.produce(
            shippingAndBanner = ProtoCheckoutShippingAndBanner(
                shippingMethods = shippingMethods,
                lightweightShippingDisclaimerType = disclaimerType,
            ),
            calculatedOrder = calculatedOrder,
            displayCurrency = USD,
            shippingMethod = shippingMethod,
        )

        val withCta = disclaimerType == LightweightShippingDisclaimerType.DISCLAIMER_WITH_CTA
        val lineItems = result.guaranteedShippingCostBreakdown.sections.flatMap { section -> section.lineItems }
        assertThat(result.shippingMethods).isEqualTo(shippingMethods)
        assertThat(result.shippingCostEstimate?.expectedCost).isEqualTo(moneyOf(10_00L, USD).takeIf { withCta })
        assertThat(result.guaranteedShippingCostBreakdown.title).isEqualTo("Shipping details")
        assertThat(lineItems.map { lineItem -> lineItem.brandName }).containsExactly("Brand ${brandToken.id}")
        assertThat(lineItems.map { lineItem -> lineItem.type }).containsExactly(GuaranteedShippingCostBreakdown.Type.FREE)
    }
}
