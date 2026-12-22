package com.faire.promos

import com.faire.brand.promos.ProductData
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.toProductData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPromoProductDataProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>): Set<ProductData> {
        return cartProducts.values.mapToSet { it.toProductData() }
    }
}
