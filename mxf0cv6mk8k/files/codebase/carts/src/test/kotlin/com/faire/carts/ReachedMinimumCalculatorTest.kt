package com.faire.carts

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val FEATURED_SHIPMENT_GROUP_IDENTIFIER = "featured"

@TagProductArea(ProductArea.CART)
internal class ReachedMinimumCalculatorTest {
    @Test
    fun `an add that takes the brand cart over the minimum just reached it`() {
        assertThat(ReachedMinimumCalculator.calculateJustReachedMinimum(brandCart(), moneyOf(100_00L, USD))).isTrue()
    }

    @Test
    fun `an add to a brand cart already over the minimum did not just reach it`() {
        assertThat(ReachedMinimumCalculator.calculateJustReachedMinimum(brandCart(), moneyOf(10_00L, USD))).isFalse()
    }

    @Test
    fun `a brand cart with per-shipment minimums never just reached the minimum`() {
        val brandCart = brandCart(featuredShipmentGroupIdentifier = FEATURED_SHIPMENT_GROUP_IDENTIFIER)

        assertThat(ReachedMinimumCalculator.calculateJustReachedMinimum(brandCart, moneyOf(100_00L, USD))).isFalse()
    }

    @Test
    fun `a brand cart whose total is above the minimum but whose amount below minimum is positive did not just reach it`() {
        val brandCart = BrandCartV2(
            total = moneyOf(250_00L, USD),
            minimumOrderAmount = moneyOf(200_00L, USD),
            amountBelowMinimum = moneyOf(50_00L, USD),
        )

        assertThat(ReachedMinimumCalculator.calculateJustReachedMinimum(brandCart, moneyOf(100_00L, USD))).isFalse()
    }

    @Test
    fun `an add that takes a shipment over the minimum just reached it`() {
        val justReached = ReachedMinimumCalculator.calculateJustReachedMinimum(
            total = moneyOf(210_00L, USD),
            minimumOrderAmount = moneyOf(200_00L, USD),
            amountAdded = moneyOf(30_00L, USD),
        )

        assertThat(justReached).isTrue()
    }

    @Test
    fun `an add that leaves a shipment under the minimum did not just reach it`() {
        val justReached = ReachedMinimumCalculator.calculateJustReachedMinimum(
            total = moneyOf(190_00L, USD),
            minimumOrderAmount = moneyOf(200_00L, USD),
            amountAdded = moneyOf(30_00L, USD),
        )

        assertThat(justReached).isFalse()
    }

    private fun brandCart(featuredShipmentGroupIdentifier: String? = null) = BrandCartV2(
        total = moneyOf(250_00L, USD),
        minimumOrderAmount = moneyOf(200_00L, USD),
        amountBelowMinimum = moneyOf(-50_00L, USD),
        featuredShipmentGroupIdentifier = featuredShipmentGroupIdentifier,
    )
}
