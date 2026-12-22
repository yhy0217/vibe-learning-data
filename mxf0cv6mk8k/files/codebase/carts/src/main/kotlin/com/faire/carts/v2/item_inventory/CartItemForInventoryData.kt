package com.faire.carts.v2.item_inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.ItemCustomization
import com.faire.yawn.project.YawnProjection

@YawnProjection
internal data class CartItemForInventoryData(
    val token: Token<CART_ITEM>,
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productCollectionToken: Token<PREPACK>?,
    val quantity: Long,
    val includesTester: Boolean,
) {
    fun toCartItemForInventoryWithCustomizations(customizations: List<ItemCustomization>): CartItemForInventoryWithCustomizations {
        return CartItemForInventoryWithCustomizations(
            cartItemToken = token,
            brandToken = brandToken,
            token = token.id,
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            productCollectionToken = productCollectionToken?.id,
            quantity = quantity,
            customizations = customizations,
            includesTester = includesTester,
        )
    }
}
