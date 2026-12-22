package com.faire.layout.recommendations.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.runIfNotNull
import com.faire.product.ProductsCache
import com.faire.recommendations.recommenders.product.filter_applier.DistinctByTaxonomyProductFilterApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

class LayoutDistinctByTaxonomyProductFilterApplier(
    private val productsCache: ProductsCache,
    private val maxProducts: Int?,
) : DistinctByTaxonomyProductFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val productsByToken = productsCache.getProductsByTokens(rawEntities)
        return rawEntities.mapNotNull { productsByToken[it] }
            .distinctBy { it.taxonomyType }
            .map { it.token }
            .runIfNotNull(maxProducts) {
                take(it)
            }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val productsCache: ProductsCache,
    ) : DistinctByTaxonomyProductFilterApplier.Factory {
        override fun create(
            audience: Unit,
            data: DistinctByTaxonomyProductFilterApplier.DistinctByTaxonomyProductFilterApplierData,
        ): DistinctByTaxonomyProductFilterApplier {
            return LayoutDistinctByTaxonomyProductFilterApplier(
                productsCache = productsCache,
                maxProducts = data.maxProducts,
            )
        }
    }
}
