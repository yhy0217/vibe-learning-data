package com.faire.carts

import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit.USD

/**
 * Builds [BrandStats] split into shipments the way carts splits a brand cart with separate order minimums. The
 * shipment classes have internal constructors, so tests get them from the injected calculator.
 *
 * The brand's amount below the minimum and its state follow the items' total against the minimum, so a test reads
 * consistent brand stats; pass [amountBelowMinimumCents] or [brandState] to describe a brand cart they don't fit.
 */
internal class BrandStatsWithShipmentsFixture @Inject constructor(
    private val brandCartShipmentsCalculator: BrandCartShipmentsCalculator,
) {
    fun create(
        subtotalCentsByCartItem: Map<CartItem, Long>,
        minimumCents: Long = 200_00L,
        amountBelowMinimumCents: Long? = null,
        brandState: BrandCartV2.State? = null,
    ): BrandStats {
        val itemTotalCents = subtotalCentsByCartItem.values.sum()
        val derivedAmountBelowMinimumCents = (minimumCents - itemTotalCents).coerceAtLeast(0L)
        return BrandStatsFixture.create(
            itemTotal = moneyOf(itemTotalCents, USD),
            minimumAmount = moneyOf(minimumCents, USD),
            amountBelowMinimum = moneyOf(amountBelowMinimumCents ?: derivedAmountBelowMinimumCents, USD),
            brandState = brandState ?: stateFor(derivedAmountBelowMinimumCents),
            shipments = brandCartShipmentsCalculator.calculate(
                cartItems = subtotalCentsByCartItem.keys.toList(),
                itemPrices = subtotalCentsByCartItem.entries.associate { (cartItem, cents) ->
                    cartItem.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                        originalTotalItemPrice = moneyOf(cents, USD),
                        discountedTotalItemPrice = moneyOf(cents, USD),
                    )
                },
                minimumAmount = moneyOf(minimumCents, USD),
                currency = USD,
            ),
        )
    }

    private fun stateFor(amountBelowMinimumCents: Long): BrandCartV2.State {
        return if (amountBelowMinimumCents > 0L) BrandCartV2.State.BELOW_MINIMUM else BrandCartV2.State.READY_FOR_CHECKOUT
    }
}
