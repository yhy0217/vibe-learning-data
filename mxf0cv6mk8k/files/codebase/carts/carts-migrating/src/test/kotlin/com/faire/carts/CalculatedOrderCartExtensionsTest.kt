package com.faire.carts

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
import com.faire.proto.data.ShippingCostEstimate
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class CalculatedOrderCartExtensionsTest {
    private val moneyChanger = FakeMoneyChanger()

    private val brandA = Token.generate<BRAND>()
    private val brandB = Token.generate<BRAND>()
    private val brandC = Token.generate<BRAND>()

    @Test
    fun `totalShippingEstimated rounds each brand estimate before summing`() {
        val calculatedOrder = calculatedOrder(
            mapOf(
                brandA to modelGeneratedEstimate(2_50L),
                brandB to modelGeneratedEstimate(10_74L),
                brandC to modelGeneratedEstimate(3_80L),
            ),
        )

        val total = calculatedOrder.totalShippingEstimated(moneyChanger = moneyChanger, displayCurrency = USD)

        assertThat(total).isEqualTo(moneyOf(18_00L, USD))
    }

    @Test
    fun `totalShippingEstimated keeps guaranteed costs unrounded`() {
        val calculatedOrder = calculatedOrder(
            mapOf(
                brandA to modelGeneratedEstimate(10_49L),
                brandB to ShippingCostEstimate(
                    expectedCost = moneyOf(5_55L, USD),
                    source = EstimatedShippingCostSource.GUARANTEED_FLAT_RATE,
                ),
            ),
        )

        val total = calculatedOrder.totalShippingEstimated(moneyChanger = moneyChanger, displayCurrency = USD)

        assertThat(total).isEqualTo(moneyOf(15_55L, USD))
    }

    @Test
    fun `insiderResidualShippingEstimated rounds each uncovered brand estimate before summing`() {
        val calculatedOrder = calculatedOrder(
            mapOf(
                brandA to modelGeneratedEstimate(2_50L),
                brandB to modelGeneratedEstimate(10_74L),
                brandC to modelGeneratedEstimate(3_80L),
            ),
        )

        val residual = calculatedOrder.insiderResidualShippingEstimated(
            moneyChanger = moneyChanger,
            displayCurrency = USD,
            coveredBrandTokens = setOf(brandC),
        )

        assertThat(residual).isEqualTo(moneyOf(14_00L, USD))
    }

    private fun modelGeneratedEstimate(expectedCostCents: Long): ShippingCostEstimate {
        return ShippingCostEstimate(
            expectedCost = moneyOf(expectedCostCents, USD),
            source = EstimatedShippingCostSource.MODEL_GENERATED,
        )
    }

    private fun calculatedOrder(estimatesByBrand: Map<Token<BRAND>, ShippingCostEstimate>): CalculatedOrder {
        val calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = Token.generate<RETAILER>(),
            displayCurrency = USD,
            brands = estimatesByBrand.mapValues { CalculatedBrandOrderFixture(subtotal = moneyOf(100_00L, USD)) },
        )
        return calculatedOrder.copy(
            brandOrdersGroups = calculatedOrder.brandOrdersGroups.mapValues { (brandToken, group) ->
                group.copy(rawShippingEstimates = mapOf(null to estimatesByBrand.getValue(brandToken)))
            },
        )
    }
}
