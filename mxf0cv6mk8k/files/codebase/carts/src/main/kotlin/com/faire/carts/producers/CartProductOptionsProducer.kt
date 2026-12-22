package com.faire.carts.producers

import com.faire.carts.v2.CartProductLoader
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.core.protos.productOptionToken
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartProductOptionsProducer @Inject internal constructor(
    private val cartProductLoader: CartProductLoader,
) : Producer {
    @Produces
    fun produces(
        @CurrentUser localeKey: LocaleKey,
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> {
        val productOptionTokens = cartItemsWithoutProductFields.mapNotNullToSet { it.productOptionToken }

        return cartProductLoader.loadCartProductOptionsForRetrieval(productOptionTokens, localeKey)
    }
}
