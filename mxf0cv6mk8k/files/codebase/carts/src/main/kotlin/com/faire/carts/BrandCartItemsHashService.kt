package com.faire.carts

import com.faire.carts.BrandCartItemsHashService.BrandCartItemHashIdentifier
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toSha256HexString
import com.faire.core.protos.ShippingWindow
import com.faire.shipments.CartItemForShippingCostEstimation
import com.faire.shipments.cost.BrandAndShippingWindow
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

@Singleton
internal class BrandCartItemsHashService @Inject constructor() {
    fun getBrandCartItemsHashPerShippingWindow(
        cartItems: Collection<CartItemForShippingCostEstimation>,
    ): Map<BrandAndShippingWindow?, String> {
        return cartItems.groupBy { BrandAndShippingWindow(it.brandToken, it.shippingWindow) }
            .mapValues { entry -> hashCartItems(entry.value) }
    }

    fun getBrandCartItemsHash(cartItems: Collection<CartItemForShippingCostEstimation>): String {
        return hashCartItems(cartItems)
    }

    private fun hashCartItems(cartItems: Collection<CartItemForShippingCostEstimation>): String {
        return cartItems.map { it.toCartItemHashIdentifier() }
            .sortedBy { it.cartItemToken }
            .joinToString("+")
            .toSha256HexString()
    }

    data class BrandCartItemHashIdentifier(
        val cartItemToken: Token<TokenType.CART_ITEM>,
        val productOptionToken: Token<TokenType.PRODUCT_OPTION>,
        val shippingWindow: ShippingWindow?,
        val quantity: Long,
    ) {
        override fun toString(): String {
            return "${cartItemToken.id}:" +
                "${productOptionToken.id}:" +
                "$quantity:" +
                "${shippingWindow?.start?.millis}:" +
                "${shippingWindow?.durationDays}"
        }
    }
}

@VisibleForTesting
internal fun CartItemForShippingCostEstimation.toCartItemHashIdentifier(): BrandCartItemHashIdentifier {
    return BrandCartItemHashIdentifier(
        cartItemToken = token,
        productOptionToken = productOptionToken,
        shippingWindow = shippingWindow,
        quantity = quantity,
    )
}
