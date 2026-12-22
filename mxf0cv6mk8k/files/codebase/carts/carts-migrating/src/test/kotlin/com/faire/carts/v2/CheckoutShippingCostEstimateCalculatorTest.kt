package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.FakeMoneyChanger
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.ShippingMethod.ShippingMethodType
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private val USD = CurrencyUnit.USD

@TagProductArea(ProductArea.SHIPPING)
internal class CheckoutShippingCostEstimateCalculatorTest {
    private val calculator = CheckoutShippingCostEstimateCalculator(moneyChanger = FakeMoneyChanger())

    @Test
    fun `restricts bounds and rounds non guaranteed estimates`() {
        val estimate = ShippingCostEstimate(
            expectedCost = moneyOf(12_34L, USD),
            source = EstimatedShippingCostSource.MODEL_GENERATED,
        )

        val result = calculator.calculateWithRestrictedBounds(
            calculatedOrder = calculatedOrder(mapOf(Token.generate<BRAND>() to estimate)),
            displayCurrency = USD,
            shippingMethod = null,
        )

        assertThat(result?.expectedCost).isEqualTo(moneyOf(12_00L, USD))
        assertThat(result?.lowerBound).isEqualTo(moneyOf(6_00L, USD))
        assertThat(result?.upperBound).isEqualTo(moneyOf(18_00L, USD))
    }

    @Test
    fun `keeps guaranteed estimates unrounded`() {
        val estimate = ShippingCostEstimate(
            expectedCost = moneyOf(12_34L, USD),
            lowerBound = moneyOf(12_34L, USD),
            upperBound = moneyOf(12_34L, USD),
            source = EstimatedShippingCostSource.GUARANTEED_FLAT_RATE,
        )

        val result = calculator.calculateWithRestrictedBounds(
            calculatedOrder = calculatedOrder(mapOf(Token.generate<BRAND>() to estimate)),
            displayCurrency = USD,
            shippingMethod = null,
        )

        assertThat(result?.expectedCost).isEqualTo(moneyOf(12_34L, USD))
        assertThat(result?.lowerBound).isEqualTo(moneyOf(12_34L, USD))
        assertThat(result?.upperBound).isEqualTo(moneyOf(12_34L, USD))
    }

    @Test
    fun `returns null when every brand has free shipping`() {
        val result = calculator.calculateWithRestrictedBounds(
            calculatedOrder = calculatedOrder(
                estimatesByBrand = mapOf(Token.generate<BRAND>() to modelGeneratedEstimate(10_00L)),
                freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
            ),
            displayCurrency = USD,
            shippingMethod = null,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `includes insider free shipping brands when the insider shipping method is selected`() {
        val result = calculator.calculateWithRestrictedBounds(
            calculatedOrder = calculatedOrder(
                estimatesByBrand = mapOf(Token.generate<BRAND>() to modelGeneratedEstimate(10_00L)),
                freeShippingReason = FreeShippingReason.INSIDER_MEMBERSHIP3_BY_RELATIONSHIP,
            ),
            displayCurrency = USD,
            shippingMethod = ShippingMethod(type = ShippingMethodType.INSIDER),
        )

        assertThat(result?.expectedCost).isEqualTo(moneyOf(10_00L, USD))
    }

    @Test
    fun `sums guaranteed and non guaranteed estimates across brands`() {
        val result = calculator.calculateWithRestrictedBounds(
            calculatedOrder = calculatedOrder(
                mapOf(
                    Token.generate<BRAND>() to modelGeneratedEstimate(10_00L),
                    Token.generate<BRAND>() to ShippingCostEstimate(
                        expectedCost = moneyOf(5_55L, USD),
                        lowerBound = moneyOf(5_55L, USD),
                        upperBound = moneyOf(5_55L, USD),
                        source = EstimatedShippingCostSource.GUARANTEED_FLAT_RATE,
                    ),
                ),
            ),
            displayCurrency = USD,
            shippingMethod = null,
        )

        assertThat(result?.expectedCost).isEqualTo(moneyOf(15_55L, USD))
    }

    private fun modelGeneratedEstimate(expectedCostCents: Long): ShippingCostEstimate = ShippingCostEstimate(
        expectedCost = moneyOf(expectedCostCents, USD),
        source = EstimatedShippingCostSource.MODEL_GENERATED,
    )

    private fun calculatedOrder(
        estimatesByBrand: Map<Token<BRAND>, ShippingCostEstimate>,
        freeShippingReason: FreeShippingReason? = null,
    ): CalculatedOrder {
        val calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = Token.generate<RETAILER>(),
            displayCurrency = USD,
            brands = estimatesByBrand.mapValues {
                CalculatedBrandOrderFixture(
                    subtotal = moneyOf(100_00L, USD),
                    freeShippingReason = freeShippingReason,
                )
            },
        )
        return calculatedOrder.copy(
            brandOrdersGroups = calculatedOrder.brandOrdersGroups.mapValues { (brandToken, group) ->
                group.copy(rawShippingEstimates = mapOf(null to estimatesByBrand.getValue(brandToken)))
            },
        )
    }
}
