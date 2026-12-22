package com.faire.carts.emulator

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.protos.augmentWithProductOptionFields
import com.faire.localization.DateFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.Cart
import com.faire.proto.data.CartItem
import com.faire.proto.data.CartItemWithoutProductFields
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TestCartItemAugmentor @Inject internal constructor(
    private val cartProductOptionDb: InMemoryCartProductOptionDb,
    private val stringTranslator: StringTranslator,
    private val dateFormatter: DateFormatter,
) {
    fun augmentWithProductFields(cart: Cart): Cart {
        val productOptionTokens = cart.items.mapToSet { it.productOptionToken!!.toToken<PRODUCT_OPTION>() }
        val cartProductOptions = cartProductOptionDb.loadCartProductOptions(productOptionTokens)

        return cart.copy(
            items = cart.items.map { augmentWithProductFields(it, cartProductOptions) },
        )
    }

    private fun augmentWithProductFields(
        item: CartItem,
        cartProductOptions: Map<Token<PRODUCT_OPTION>, InMemoryCartProductOption>,
    ): CartItem {
        val cartItem = CartItemWithoutProductFields(item)
        val productOption = cartProductOptions.getValue(item.productOptionToken!!.toToken())

        return cartItem.augmentWithProductOptionFields(
            expectedShipDateMillis = productOption.expectedShipWindow?.start?.millis,
            expectedShipWindowDays = productOption.expectedShipWindow?.durationDays?.toLong(),
            preorderable = productOption.orderabilityType == ProductOption.OrderabilityType.PREORDER,
            allowSalesWhenOutOfStock = null, // value comes from product, but not yet implemented in the test client
            stringTranslator = stringTranslator,
            dateFormatter = dateFormatter,
        )
    }
}
