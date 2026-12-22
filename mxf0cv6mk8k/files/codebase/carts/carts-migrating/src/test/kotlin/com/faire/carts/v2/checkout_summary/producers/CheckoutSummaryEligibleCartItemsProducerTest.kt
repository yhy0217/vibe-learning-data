package com.faire.carts.v2.checkout_summary.producers

import com.faire.api.isNotFound
import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandCartShipmentsTestFixture
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartItem
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryEligibleCartItemsProducerTest {
    private val producer = CheckoutSummaryEligibleCartItemsProducer()

    private val readyBrandToken = Token.generate<BRAND>()
    private val belowMinimumBrandToken = Token.generate<BRAND>()
    private val partialBrandToken = Token.generate<BRAND>()

    private val readyItem1 = cartItem(readyBrandToken)
    private val readyItem2 = cartItem(readyBrandToken)
    private val belowMinimumItem = cartItem(belowMinimumBrandToken)
    private val partialAboveItem = cartItem(partialBrandToken)
    private val partialBelowItem = cartItem(partialBrandToken)

    private val brandStats = mapOf(
        readyBrandToken to brandStats(readyBrandToken, BrandCartV2.State.READY_FOR_CHECKOUT),
        belowMinimumBrandToken to brandStats(belowMinimumBrandToken, BrandCartV2.State.BELOW_MINIMUM),
        partialBrandToken to brandStats(
            partialBrandToken,
            BrandCartV2.State.READY_FOR_CHECKOUT,
            shipments = BrandCartShipmentsTestFixture.create(
                shipments = listOf(
                    BrandCartShipmentsTestFixture.createShipment(
                        cartItemTokens = listOf(partialAboveItem.token!!.toToken<CART_ITEM>()),
                    ),
                    BrandCartShipmentsTestFixture.createShipment(
                        cartItemTokens = listOf(partialBelowItem.token!!.toToken<CART_ITEM>()),
                        amountBelowMinimum = moneyOf(10_00L, CurrencyUnit.USD),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `skips below-minimum brands and below-minimum shipments`() {
        val result = producer.produce(
            cartItems = listOf(partialBelowItem, readyItem1, belowMinimumItem, partialAboveItem, readyItem2),
            brandStats = brandStats,
        )

        assertThat(result).containsExactly(partialAboveItem, readyItem1, readyItem2)
    }

    @Test
    fun `does not include items of a below-minimum brand`() {
        val result = producer.produce(cartItems = listOf(belowMinimumItem), brandStats = brandStats)

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps every item of a ready brand without shipments`() {
        val result = producer.produce(cartItems = listOf(readyItem1, readyItem2), brandStats = brandStats)

        assertThat(result).containsExactly(readyItem1, readyItem2)
    }

    @Test
    fun `fails with not found when a cart item has no brand stats`() {
        assertThatThrownBy {
            producer.produce(cartItems = listOf(partialAboveItem), brandStats = brandStats - partialBrandToken)
        }.isNotFound("BrandCart for $partialBrandToken not found.")
    }

    private fun cartItem(brandToken: Token<BRAND>): CartItem = CartItem(
        token = Token.generate<CART_ITEM>().id,
        brandToken = brandToken.id,
        productToken = Token.generate<PRODUCT>().id,
        quantity = 2L,
    )

    private fun brandStats(
        brandToken: Token<BRAND>,
        state: BrandCartV2.State,
        shipments: BrandCartShipments? = null,
    ): BrandStats = BrandStats(
        brandToken = brandToken,
        brandName = "brand",
        minimumAmount = moneyOf(100_00L, CurrencyUnit.USD),
        maximumAmount = moneyOf(0L, CurrencyUnit.USD),
        availableToShipTotal = moneyOf(100_00L, CurrencyUnit.USD),
        itemTotal = moneyOf(100_00L, CurrencyUnit.USD),
        originalItemTotal = moneyOf(100_00L, CurrencyUnit.USD),
        amountBelowMinimum = moneyOf(0L, CurrencyUnit.USD),
        amountOverMaximum = moneyOf(0L, CurrencyUnit.USD),
        brandState = state,
        shipments = shipments,
    )
}
