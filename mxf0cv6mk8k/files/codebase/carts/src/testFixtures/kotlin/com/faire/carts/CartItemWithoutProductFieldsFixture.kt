package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.money.moneyOf
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.FaireMoney

internal object CartItemWithoutProductFieldsFixture {
    fun create(
        cartItemToken: String = Token.generate<CART_ITEM>().id,
        brandToken: Token<BRAND> = Token.generate<BRAND>(),
        productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate<PRODUCT_OPTION>(),
        productCollectionToken: Token<PREPACK>? = null,
        quantity: Long = 1L,
        price: FaireMoney = moneyOf(10_00L, "USD"),
        retailPrice: FaireMoney = moneyOf(10_00L, "USD"),
        testerPrice: FaireMoney? = null,
        includesTester: Boolean = false,
        savedForLater: Boolean = false,
        addedToCartAt: Long = 1700000000000L,
        updatedAt: Long = 1700000000000L,
        createdAt: Long = 1700000000000L,
        checkedOutAt: Long? = null,
        preordered: Boolean = false,
        expectedShipDate: Long? = null,
        expectedShipWindowDays: Long? = null,
        allowSalesWhenOutOfStock: Boolean? = null,
    ): CartItemWithoutProductFields {
        val cartItem = CartItem(
            token = cartItemToken,
            brandToken = brandToken.id,
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            productCollectionToken = productCollectionToken?.id,
            quantity = quantity,
            price = price,
            retailPrice = retailPrice,
            testerPrice = testerPrice,
            includesTester = includesTester,
            savedForLater = savedForLater,
            addedToCartAt = addedToCartAt,
            updatedAt = updatedAt,
            createdAt = createdAt,
            checkedOutAt = checkedOutAt,
            preordered = preordered,
            expectedShipDate = expectedShipDate,
            expectedShipWindowDays = expectedShipWindowDays,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        )

        return CartItemWithoutProductFields(cartItem = cartItem)
    }
}
