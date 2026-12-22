// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.wire.response_filters

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapNotNullValues
import com.faire.core.cache.WireCache
import com.faire.core.cache.getBrandsWithTokens
import com.faire.product.AutoCapitalizationFactory
import com.faire.product.ProductsCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BackendAutoCapitalizationFactoryDataLoader @Inject constructor(
    private val wireCache: WireCache,
    private val productsCache: ProductsCache,
) : AutoCapitalizationFactory.DataLoader<Token<PRODUCT>> {
    override fun loadProductContexts(
        products: Set<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>?,
        shouldLoadDescription: Boolean,
    ): Map<Token<PRODUCT>, AutoCapitalizationFactory.ProductContext> {
        val productsMap = productsCache.getProductsByTokens(products)
        val allBrandTokens = productsMap.values.mapNotNullToSet { it.brandToken }
        val brandNames = wireCache.getBrandsWithTokens(allBrandTokens).mapNotNullValues { (_, brand) -> brand.name }
        return productsMap.mapValues { (_, product) ->
            val brandToken = product.brandToken
            AutoCapitalizationFactory.ProductContext(
                name = product.name,
                description = product.description,
                brandName = brandNames.getValue(brandToken),
                oldName = null,
                oldDescription = null,
            )
        }
    }
}
