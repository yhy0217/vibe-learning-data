package com.faire.carts.v2

import com.faire.carts.CartItemGroupKey
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.proto.data.CartItem

internal fun Collection<CartItem>.partitionPrepacksAndOpenSizingItems(
    products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
): Triple<List<CartItem>, Map<Token<PREPACK>, List<CartItem>>, Map<CartItemGroupKey, List<CartItem>>> {
    val (prepackCartItems, nonPrepackCartItems) = partition { it.productCollectionToken != null }

    val (openSizingCartItems, singleCartItems) = nonPrepackCartItems.partition { cartItem ->
        products.getValue(cartItem.productToken!!.toToken()).isOpenSizing
    }

    val cartItemsByCollectionToken = prepackCartItems.groupBy { it.productCollectionToken!!.toToken<PREPACK>() }

    val cartItemsByStyleWithOptionShipDates = openSizingCartItems.groupBy { cartItem ->
        val productOptionToken = cartItem.productOptionToken!!.toToken<PRODUCT_OPTION>()
        cartItem.createCartItemGroupKey(
            productOption = productOptions.getValue(productOptionToken),
            styleKey = styleKeysByProductOptionToken[productOptionToken],
        )
    }

    return Triple(singleCartItems, cartItemsByCollectionToken, cartItemsByStyleWithOptionShipDates)
}
