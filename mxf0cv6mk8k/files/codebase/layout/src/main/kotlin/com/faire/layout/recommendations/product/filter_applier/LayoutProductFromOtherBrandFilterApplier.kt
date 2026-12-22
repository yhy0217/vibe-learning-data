package com.faire.layout.recommendations.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.recommendations.recommenders.product.filter_applier.ProductFromOtherBrandFilterApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

class LayoutProductFromOtherBrandFilterApplier(
    private val wireCache: WireCache,
    private val productToken: Token<PRODUCT>,
) : ProductFromOtherBrandFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val sourceBrandToken = wireCache.getProduct(productToken).brandToken
        val products = wireCache.getProductsByTokens(rawEntities)
        return rawEntities.filter { token ->
            val product = products[token]
            product != null && product.brandToken != sourceBrandToken
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val wireCache: WireCache,
    ) : ProductFromOtherBrandFilterApplier.Factory {
        override fun create(
            audience: Unit,
            data: ProductFromOtherBrandFilterApplier.ProductFromOtherBrandFilterApplierData,
        ): ProductFromOtherBrandFilterApplier {
            return LayoutProductFromOtherBrandFilterApplier(wireCache, data.productToken)
        }
    }
}
