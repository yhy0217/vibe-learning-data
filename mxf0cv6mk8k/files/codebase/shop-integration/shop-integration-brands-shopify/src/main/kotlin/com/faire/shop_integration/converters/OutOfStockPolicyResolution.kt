package com.faire.shop_integration.converters

import com.faire.common.Token
import com.faire.common.TokenType.BRAND

internal data class OutOfStockPolicyResolution(
    val brandToken: Token<BRAND>,
    val productIdentifier: String,
    val optionSellsWhenOutOfStock: List<Boolean?>,
) {
    val allowSalesWhenOutOfStock: Boolean
        get() = ShopifyProductOutOfStockPolicyResolver.determineProductSellsWhenOutOfStock(optionSellsWhenOutOfStock)
}
