package com.faire.carts.producers

import com.faire.carts.CartsAutoCapitalizationFactoryDataLoader
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.AutoCapitalization
import com.faire.product.AutoCapitalizationFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AutoCapitalizationProducer @Inject internal constructor(
    private val autoCapitalizationFactory: AutoCapitalizationFactory<
        CartProductForCartRetrieval,
        CartsAutoCapitalizationFactoryDataLoader,
        >,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    ): AutoCapitalization {
        return autoCapitalizationFactory.computeCapitalization(
            products = cartProducts.values.toSet(),
            retailerToken = cartRetailer.token,
            shouldLoadDescription = false,
        )
    }
}
