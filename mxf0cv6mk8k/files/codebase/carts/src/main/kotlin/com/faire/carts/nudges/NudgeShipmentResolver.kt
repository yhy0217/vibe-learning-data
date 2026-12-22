package com.faire.carts.nudges

import com.faire.carts.producers.ShipmentLabelFormatter
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NudgeShipmentResolver @Inject constructor(
    private val shipmentLabelFormatter: ShipmentLabelFormatter,
) {
    fun resolve(
        brandStats: BrandStats,
        brandCartItems: List<CartItem>,
        visitCartItemToken: Token<CART_ITEM>?,
    ): NudgeShipment {
        val totals = brandStats.featuredShipmentTotals(visitCartItemToken)
        val featured = totals.featured
        return NudgeShipment(
            total = totals.featuredSubtotal,
            amountBelowMinimum = totals.amountBelowMinimum,
            checkoutTotal = totals.checkoutTotal,
            cartItems = featured?.let { featuredCartItems(brandCartItems, it) } ?: brandCartItems,
            label = featured?.let { featuredLabel(brandStats.shipments?.shipments.orEmpty(), it) },
        )
    }

    private fun featuredCartItems(brandCartItems: List<CartItem>, featured: BrandCartShipment): List<CartItem> {
        val featuredCartItemTokens = featured.cartItemTokens.toSet()
        return brandCartItems.filter { it.token!!.toToken<CART_ITEM>() in featuredCartItemTokens }
    }

    private fun featuredLabel(shipments: List<BrandCartShipment>, featured: BrandCartShipment): String? {
        val count = shipments.size
        if (count < 2) return null
        return shipmentLabelFormatter.orderLabel(position = shipments.indexOf(featured) + 1, count = count)
    }

    data class NudgeShipment(
        val total: FaireMoney,
        val amountBelowMinimum: FaireMoney,
        val checkoutTotal: FaireMoney,
        val cartItems: List<CartItem>,
        val label: String?,
    )
}
