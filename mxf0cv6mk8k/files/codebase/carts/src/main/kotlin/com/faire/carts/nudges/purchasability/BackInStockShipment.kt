package com.faire.carts.nudges.purchasability

import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM

/**
 * The shipment that holds a restocked item and its place among the brand cart's shipments ([position] of [count],
 * 1-based, in display order). With separate order minimums only a shipment at or above the minimum checks out, so
 * the back-in-stock alert describes this shipment rather than the whole brand cart.
 */
internal data class BackInStockShipment(val shipment: BrandCartShipment, val position: Int, val count: Int)

/**
 * The shipment holding [cartItemToken], when this brand cart splits into two or more shipments; else null.
 *
 * Also null when no shipment holds the item, which happens when its quantity changed between the alert's candidate
 * query and the cart load.
 */
internal fun BrandStats.shipmentHolding(cartItemToken: Token<CART_ITEM>): BackInStockShipment? {
    val brandCartShipments = shipments?.shipments?.takeIf { it.size >= 2 } ?: return null
    val index = brandCartShipments.indexOfFirst { cartItemToken in it.cartItemTokens }
    if (index < 0) return null

    return BackInStockShipment(shipment = brandCartShipments[index], position = index + 1, count = brandCartShipments.size)
}
