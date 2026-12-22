package com.faire.layout.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.LayoutEntitiesProvider
import com.faire.recommendations.recommenders.product.filter_applier.BrandProductCountFilterApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class LayoutBrandProductCountFilterApplier(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val maxProductsFromSameBrand: Int,
) : BrandProductCountFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val products = layoutEntitiesProvider.getLayoutProductsByToken(rawEntities)
        val limitedProductTokens = rawEntities
            .groupBy { products[it]?.brandToken ?: "" }
            .values
            .flatMap { it.take(maxProductsFromSameBrand) }
            .toSet()

        return rawEntities.filter { it in limitedProductTokens }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val layoutEntitiesProvider: LayoutEntitiesProvider,
    ) : BrandProductCountFilterApplier.Factory {
        override fun create(
            audience: Unit,
            data: BrandProductCountFilterApplier.BrandProductCountFilterApplierData,
        ): BrandProductCountFilterApplier {
            return LayoutBrandProductCountFilterApplier(
                layoutEntitiesProvider,
                data.maxProductsFromSameBrand,
            )
        }
    }
}
