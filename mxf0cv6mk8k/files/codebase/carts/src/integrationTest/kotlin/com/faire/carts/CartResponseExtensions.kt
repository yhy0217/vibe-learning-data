package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ProductOption
import com.faire.proto.iso3166.ISO3166Alpha3

internal fun CartV2.getSingleCartItem(): CartItemV2 {
    return brandCarts.single().cartItems.values.single()
}

internal fun CartV2.getAllCartItems(): List<CartItemV2> {
    return brandCarts.flatMap { it.cartItems.values }
}

internal fun CartV2.getAllCartItemIssues(): List<CartItemIssue> {
    return brandCarts.flatMap { it.cartItems.values }.flatMap { it.issues }
}

internal fun CartV2.getAllCartItemsWithIssues(): List<CartItemV2> {
    return brandCarts.flatMap { it.cartItems.values }.filter { it.issues.isNotEmpty() }
}

internal fun CartV2.getSingleRemovedCartItem(): CartItemV2 {
    return brandCarts.single().removedCartItems.values.single()
}

internal fun UpdateCartResponseV2.getSingleCartItem(): CartItemV2 {
    return brandCarts.single().cartItems.values.single()
}

internal fun UpdateCartResponseV2.getAllCartItems(): List<CartItemV2> {
    return brandCarts.flatMap { it.cartItems.values }
}

internal fun UpdateCartResponseV2.getAllCartItemsWithIssues(): List<CartItemV2> {
    return brandCarts.flatMap { it.cartItems.values }.filter { it.issues.isNotEmpty() }
}

internal fun UpdateCartResponseV2.singleAddedItemToken(): Token<CART_ITEM> {
    return updatedBrandData.single().updatedCartItemTokens.single().toToken()
}

internal fun List<ProductOption.Price>.findPrice(country: ISO3166Alpha3): ProductOption.Price? {
    return firstOrNull { it.geoConstraint?.country == country }
}

internal fun UpdateCartResponseV2.getSingleBrandCartToken(): Token<BRAND_CART> {
    return brandCarts.single().token!!.toToken()
}
