package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.ProductCollection

internal data class CartPrepackStructure(
    val token: Token<PREPACK>,
    val brandToken: Token<BRAND>,
    val state: ProductCollection.State,
    val prepackStructure: String?,
    val hasPreorders: Boolean?,
    val items: List<Item>,
) {
    internal data class Item(
        val token: Token<PREPACK_ITEM>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val quantityPerPack: Long,
    )
}
