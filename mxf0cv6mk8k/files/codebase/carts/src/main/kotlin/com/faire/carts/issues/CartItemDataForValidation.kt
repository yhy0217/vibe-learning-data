package com.faire.carts.issues

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.ProductCollection
import com.faire.yawn.project.YawnProjection
import org.joda.money.CurrencyUnit

@YawnProjection
internal data class CartItemDataForValidation(
    val token: Token<CART_ITEM>,
    val version: Long,
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
    val brandCartToken: Token<BRAND_CART>?,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productCollectionToken: Token<PREPACK>?,
    val quantity: Long,
    val includesTester: Boolean,
    val testerPriceCents: Long?,
    val priceCents: Long,
    val currency: CurrencyUnit,
    val hasPositiveQuantity: Boolean,
    val productCollectionType: ProductCollection.Type?,
) {
    fun isPrePack(): Boolean = productCollectionType == ProductCollection.Type.PREPACK
}
