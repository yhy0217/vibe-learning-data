package com.faire.carts.producers

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductLoader
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartUpdateCustomizationDataProducer @Inject internal constructor(
    private val cartProductLoader: CartProductLoader,
) : Producer {
    @Produces
    fun produces(cartItemsToModify: List<UpdateRequestCartItem>): CartUpdateCustomizationData {
        val productCustomizationTokens = cartItemsToModify
            .flatMap { it.customizations }
            .map { it.productCustomizationToken!!.toToken<PRODUCT_CUSTOMIZATION>() }

        return CartUpdateCustomizationData(
            productCustomizations = cartProductLoader.loadProductCustomizations(productCustomizationTokens),
        )
    }
}
