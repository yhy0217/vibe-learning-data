package com.faire.carts

import com.faire.carts.cache.getBrands
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapNotNullValues
import com.faire.core.cache.WireCache
import com.faire.product.AutoCapitalizationFactory
import com.faire.product.AutoCapitalizationFactory.ProductContext
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsAutoCapitalizationFactoryDataLoader @Inject constructor(
    private val wireCache: WireCache,
) : AutoCapitalizationFactory.DataLoader<CartProductForCartRetrieval> {
    @Trace
    override fun loadProductContexts(
        products: Set<CartProductForCartRetrieval>,
        retailerToken: Token<RETAILER>?,
        shouldLoadDescription: Boolean,
    ): Map<Token<PRODUCT>, ProductContext> {
        val cachedCartDataProducts = products.associateBy { it.token }
        val allBrandTokens = cachedCartDataProducts.values.mapNotNullToSet { it.brandToken }
        val brandNames = wireCache.getBrands(allBrandTokens).mapNotNullValues { (_, brand) -> brand.name }

        return cachedCartDataProducts.mapValues { (_, product) ->
            val brandToken = product.brandToken
            ProductContext(
                name = product.name!!,
                description = null, // Not used in carts
                brandName = brandNames.getValue(brandToken),
                oldName = null,
                oldDescription = null, // Not used in carts
            )
        }
    }
}
