package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.orders.CalculatedBrandOrder
import com.faire.orders.CalculatedBrandOrdersGroup
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedShipmentItem
import com.faire.proto.carts.GuaranteedShippingCostBreakdown.Type.FAIRE_FUNDED
import com.faire.proto.carts.GuaranteedShippingCostBreakdown.Type.FREE
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.EstimatedShippingCostSource.GUARANTEED_FLAT_RATE
import com.faire.proto.data.EstimatedShippingCostSource.UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING
import com.faire.proto.data.EstimatedShippingCostSource.UPM_FAIRE_FUNDED_GUARANTEED_SHIPPING
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.LocalDate
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val retailerToken = Token.generate<RETAILER>()

@TagProductArea(ProductArea.CHECKOUT)
internal class GuaranteedShippingCostBreakdownCalculatorTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val dateFormatter = mockk<DateFormatter>()
    private lateinit var calculator: GuaranteedShippingCostBreakdownCalculator

    @BeforeEach
    fun setup() {
        calculator = GuaranteedShippingCostBreakdownCalculator(
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )
        every { dateFormatter.format(any<LocalDate>(), any<FaireDateFormat>()) } returns "Jan 2026"
        every { stringTranslator.get("checkout_shipping_breakdown.title.mixed_shipping") } returns "Shipping details"
        every { stringTranslator.get("checkout_shipping_breakdown.section_title.ships_asap") } returns "Ships ASAP"
        every { stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.faire_fixed") } returns
            "Fixed Shipping"
    }

    @Test
    fun `all Faire-funded guaranteed shipping shipments use faire_funded_fixed description and Fixed Shipping type name`() {
        val faireFundedFixedShippingDescription =
            "The shipping price for this order is fixed—the price you see is the price you pay."
        every {
            stringTranslator.get("checkout.shipping_method.faire_funded_fixed.description")
        } returns faireFundedFixedShippingDescription

        val order = calculatedOrder(
            brandOrder("Brand A", UPM_FAIRE_FUNDED_GUARANTEED_SHIPPING),
            brandOrder("Brand B", UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING),
        )

        val breakdown = calculator.calculate(order)

        assertThat(breakdown.description).isEqualTo(faireFundedFixedShippingDescription)
        val lineItems = breakdown.sections.flatMap { it.lineItems }
        assertThat(lineItems.map { it.type }).containsOnly(FAIRE_FUNDED)
        assertThat(lineItems.map { it.typeName }).containsOnly("Fixed Shipping")
    }

    @Test
    fun `mixed Faire-funded guaranteed shipping and brand-own flat rate uses mixed faire_funded description`() {
        val mixedFaireFundedFixedShippingDescription =
            "Shipping is fixed for this order. Some rates may be covered by Faire or set by the brand."
        every {
            stringTranslator.get("checkout.shipping_method.faire_funded_mixed_fixed.description")
        } returns mixedFaireFundedFixedShippingDescription
        every {
            stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.flat_rate")
        } returns "Flat rate"

        val order = calculatedOrder(
            brandOrder("Faire-funded guaranteed shipping brand", UPM_FAIRE_FUNDED_GUARANTEED_SHIPPING),
            brandOrder("Self-Serve Brand", GUARANTEED_FLAT_RATE),
        )

        val breakdown = calculator.calculate(order)

        assertThat(breakdown.description).isEqualTo(mixedFaireFundedFixedShippingDescription)
        val lineItemsByBrand = breakdown.sections.flatMap { it.lineItems }.associateBy { it.brandName }
        assertThat(lineItemsByBrand.getValue("Faire-funded guaranteed shipping brand").typeName)
            .isEqualTo("Fixed Shipping")
        assertThat(lineItemsByBrand.getValue("Self-Serve Brand").typeName).isEqualTo("Flat rate")
    }

    @Test
    fun `mixed free and Faire-funded guaranteed shipping uses mixed faire_funded description`() {
        val mixedFaireFundedFixedShippingDescription =
            "Shipping is fixed for this order. Some rates may be covered by Faire or set by the brand."
        every {
            stringTranslator.get("checkout.shipping_method.faire_funded_mixed_fixed.description")
        } returns mixedFaireFundedFixedShippingDescription
        every {
            stringTranslator.get("checkout_shipping_breakdown.shipping_type_name.free")
        } returns "Free"

        val order = calculatedOrder(
            freeBrandOrder("Free shipping brand"),
            brandOrder("Faire-funded guaranteed shipping brand", UPM_FAIRE_FUNDED_FLAT_RATE_SHIPPING),
        )

        val breakdown = calculator.calculate(order)

        assertThat(breakdown.description).isEqualTo(mixedFaireFundedFixedShippingDescription)
        val lineItemsByBrand = breakdown.sections.flatMap { it.lineItems }.associateBy { it.brandName }
        assertThat(lineItemsByBrand.getValue("Free shipping brand").type).isEqualTo(FREE)
        assertThat(lineItemsByBrand.getValue("Faire-funded guaranteed shipping brand").type).isEqualTo(FAIRE_FUNDED)
    }

    private fun calculatedOrder(vararg groups: Pair<Token<BRAND>, CalculatedBrandOrdersGroup>): CalculatedOrder {
        return CalculatedOrder(
            retailerToken = retailerToken,
            retailerCurrency = USD,
            brandOrdersGroups = groups.toMap(),
        )
    }

    private fun brandOrder(
        brandName: String,
        source: EstimatedShippingCostSource,
    ): Pair<Token<BRAND>, CalculatedBrandOrdersGroup> {
        return brandOrder(
            brandName = brandName,
            source = source,
            retailerCostCents = 500L,
        )
    }

    private fun freeBrandOrder(brandName: String): Pair<Token<BRAND>, CalculatedBrandOrdersGroup> {
        return brandOrder(
            brandName = brandName,
            source = null,
            retailerCostCents = 0L,
        )
    }

    private fun brandOrder(
        brandName: String,
        source: EstimatedShippingCostSource?,
        retailerCostCents: Long,
    ): Pair<Token<BRAND>, CalculatedBrandOrdersGroup> {
        val brandToken = Token.generate<BRAND>()
        val shipment = CalculatedShipmentItem(
            shipmentItemToken = null,
            retailerCost = moneyOf(retailerCostCents, USD),
            estimationSource = source,
        )
        val brandOrder = CalculatedBrandOrder(
            token = Token.generate<BRAND_ORDER>(),
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandName = brandName,
            items = listOf(),
            retailerCurrency = USD,
            brandCurrency = USD,
            brandToRetailerExchangeRate = CurrencyConversionRate(fromCurrency = USD.code, toCurrency = USD.code, rate = 1.0),
            isPreorder = false,
            shippingWindow = null,
            evaluatedOrderLevelDiscounts = listOf(),
            taxItems = listOf(),
            retailerBalance = moneyOf(0L, USD),
            shipments = listOf(shipment),
        )
        return brandToken to CalculatedBrandOrdersGroup(
            retailerToken = retailerToken,
            retailerCurrency = USD,
            brandToken = brandToken,
            brandName = brandName,
            brandOrders = listOf(brandOrder),
            appliedBrandPromos = listOf(),
            rawShippingEstimates = mapOf(),
            freeDutiesReason = null,
        )
    }
}
