package com.faire.carts.emulator

import com.faire.carts.proto.LeanBrandCart
import com.faire.carts.proto.LeanCart
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.proto.carts.CartV2
import com.faire.proto.data.Cart
import org.joda.time.DateTime

/**
 * This class is used to represent a cart in the emulator. It is used to store the state of the cart, and to convert
 * the cart to a proto.
 */
class TestCart(
    val token: Token<CART>,
    var retailerToken: Token<RETAILER>? = null,
    var active: Boolean = true,
    val isForPurchaseOrder: Boolean = false,
    val createdAt: DateTime?,
    var version: Long = 1,
) {
    var brandCarts = mutableListOf<TestBrandCart>()

    fun getRequestedShipDates(): Map<String, Long> {
        return brandCarts
            .filter { it.requestedShipDate != null }
            .associate { it.brandToken.id to it.requestedShipDate!!.millis }
    }

    fun toCartProto(): Cart {
        return Cart(
            token = token.id,
            items = brandCarts
                .asSequence()
                .flatMap { it.cartItems }
                .filter { it.quantity > 0 }
                .sortedBy { it.updatedAt }
                .map { it.toCartItem() }
                .toList(),
        )
    }

    fun toCartV2Proto(): CartV2 {
        return CartV2(
            token = token.id,
            brandCarts = brandCarts.map { it.toBrandCartV2Proto() },
        )
    }

    fun toLeanCartProto(includeOnlySelectedItems: Boolean = false): LeanCart {
        return LeanCart(
            token = this.token.id,
            active = this.active,
            retailerToken = this.retailerToken?.id,
            isForPurchaseOrder = this.isForPurchaseOrder,
            items = this.brandCarts
                .asSequence()
                .flatMap { it.cartItems }
                .filter { it.quantity > 0 }
                .filter { !includeOnlySelectedItems || it.selected }
                .map { it.toLeanCartItemProto() }
                .toList(),
            createdAt = this.createdAt?.millis,
            version = this.version,
            requestedShipDates = getRequestedShipDates(),
            brandTokenToBrandCart = getBrandTokensToBrandCart(),
        )
    }

    fun getBrandTokensToBrandCart(): Map<String, LeanBrandCart> {
        return this.brandCarts.associate { brandCart ->
            brandCart.brandToken.id to LeanBrandCart(
                token = brandCart.token.id,
                brandToken = brandCart.brandToken.id,
                fbfBenefitsType = brandCart.fulfilledByFaireBenefitsType,
                lastUpdatedByRetailerAt = 1735689600000L,
            )
        }
    }
}
