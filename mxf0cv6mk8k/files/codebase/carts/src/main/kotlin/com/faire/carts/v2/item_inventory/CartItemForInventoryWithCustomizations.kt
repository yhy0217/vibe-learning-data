package com.faire.carts.v2.item_inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.ItemCustomization

/**
 * Data class containing the cart item information needed for inventory fetching.
 */
data class CartItemForInventoryWithCustomizations(
    val cartItemToken: Token<CART_ITEM>,
    val brandToken: Token<BRAND>,
    val token: String,
    val productToken: String?,
    val productOptionToken: String?,
    val productCollectionToken: String?,
    val quantity: Long,
    val customizations: List<ItemCustomization>,
    val includesTester: Boolean?,
)
