package com.faire.carts.producers

import com.faire.carts.CartItemFixture
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.FakeMoneyChanger
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class PrepackPriceCalculatorTest {
    private val prepackPriceCalculator = PrepackPriceCalculator(moneyChanger = FakeMoneyChanger())

    @Test
    fun `compute returns expected aggregates when all items share priceCurrency`() {
        val prepackToken = Token.generate<PREPACK>()
        val items = listOf(
            CartItemFixture.create(
                quantity = 2L,
                price = moneyOf(10_00L, GBP),
                retailPrice = moneyOf(20_00L, GBP),
                productCollectionToken = prepackToken,
            ),
            CartItemFixture.create(
                quantity = 4L,
                price = moneyOf(5_00L, GBP),
                retailPrice = moneyOf(10_00L, GBP),
                productCollectionToken = prepackToken,
            ),
        )

        val result = prepackPriceCalculator.compute(
            cartItemsForCollection = items,
            prepackQuantity = 2L,
            priceCurrency = GBP.code,
        )

        assertThat(result.totalPrice).isEqualTo(moneyOf(40_00L, GBP))
        assertThat(result.price).isEqualTo(moneyOf(20_00L, GBP))
        assertThat(result.retailPrice).isEqualTo(moneyOf(40_00L, GBP))
        assertThat(result.perUnitWholesalePrice).isEqualTo(moneyOf(6_67L, GBP))
        assertThat(result.perUnitRetailPrice).isEqualTo(moneyOf(13_33L, GBP))
    }

    @Test
    fun `compute converts each item into priceCurrency when items have mixed currencies`() {
        val prepackToken = Token.generate<PREPACK>()
        val items = listOf(
            CartItemFixture.create(
                quantity = 1L,
                price = moneyOf(10_00L, GBP),
                retailPrice = moneyOf(20_00L, GBP),
                productCollectionToken = prepackToken,
            ),
            CartItemFixture.create(
                quantity = 1L,
                price = moneyOf(10_00L, USD),
                retailPrice = moneyOf(20_00L, USD),
                productCollectionToken = prepackToken,
            ),
        )

        val result = prepackPriceCalculator.compute(
            cartItemsForCollection = items,
            prepackQuantity = 1L,
            priceCurrency = GBP.code,
        )

        assertThat(result.totalPrice).isEqualTo(moneyOf(17_00L, GBP))
        assertThat(result.retailPrice).isEqualTo(moneyOf(34_00L, GBP))
        assertThat(result.price).isEqualTo(moneyOf(17_00L, GBP))
    }

    @Test
    fun `compute returns zero prices when prepackQuantity is zero`() {
        val prepackToken = Token.generate<PREPACK>()
        val items = listOf(
            CartItemFixture.create(
                quantity = 2L,
                price = moneyOf(10_00L, GBP),
                retailPrice = moneyOf(20_00L, GBP),
                productCollectionToken = prepackToken,
            ),
        )

        val result = prepackPriceCalculator.compute(
            cartItemsForCollection = items,
            prepackQuantity = 0L,
            priceCurrency = GBP.code,
        )

        val zero = moneyOf(0, GBP)
        assertThat(result.totalPrice).isEqualTo(zero)
        assertThat(result.price).isEqualTo(zero)
        assertThat(result.retailPrice).isEqualTo(zero)
        assertThat(result.perUnitWholesalePrice).isEqualTo(zero)
        assertThat(result.perUnitRetailPrice).isEqualTo(zero)
    }
}
