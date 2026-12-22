package com.faire.carts.producers

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductLoader
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartUpdateProductDataProducer @Inject internal constructor(
    private val cartProductLoader: CartProductLoader,
) : Producer {
    @Produces
    fun produces(
        @CurrentUser localeKey: LocaleKey,
        cartItemsToModify: List<UpdateRequestCartItem>,
    ): CartUpdateProductData {
        val productOptionTokenToProductOption = cartProductLoader
            .loadCartProductOptionsForUpdate(cartItemsToModify.map { it.productOptionToken }, localeKey)

        val productTokenToProduct = cartProductLoader
            .loadCartProductsForUpdate(productOptionTokenToProductOption.map { it.value.productToken }, localeKey)

        return CartUpdateProductData(
            productOptionTokenToProductOption = productOptionTokenToProductOption,
            productTokenToProduct = productTokenToProduct,
        )
    }
}
