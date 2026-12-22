package com.faire.carts.producers

import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.protos.productToken
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartProductsProducer @Inject internal constructor(
    private val cartProductLoader: CartProductLoader,
) : Producer {
    @Produces
    fun produces(
        @CurrentUser localeKey: LocaleKey,
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
    ): Map<Token<PRODUCT>, CartProductForCartRetrieval> {
        val productTokens = cartItemsWithoutProductFields.mapToSet { it.productToken }

        return cartProductLoader.loadCartProductsForRetrieval(productTokens, localeKey)
    }
}
