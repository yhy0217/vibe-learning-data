package com.faire.recommendations.product.filter_applier

import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.product.ProductRecommendationHelper
import com.faire.recommendations.recommenders.product.filter_applier.SameC3CategoryProductFilterApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

class RealSameC3CategoryProductFilterApplier(
    private val productRecommendationHelper: ProductRecommendationHelper,
    private val categoryTreeService: CategoryTreeService,
    private val sourceProductToken: Token<PRODUCT>,
) : SameC3CategoryProductFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val productTaxonomiesAndCategories = productRecommendationHelper.getTaxonomyTypesAndCategoriesForProducts(
            productTokens = listOf(sourceProductToken) + rawEntities,
            categoryTree = categoryTreeService.getTree(),
        )
        val sourceProductC3s = productTaxonomiesAndCategories[
            sourceProductToken,
        ]?.categoryPathIdentifiersByLevel?.get(3)?.toSet()
        return if (sourceProductC3s?.isNotEmpty() == true) {
            rawEntities.filter { productToken ->
                val productC3 = productTaxonomiesAndCategories[productToken]?.categoryPathIdentifiersByLevel?.get(3) ?: listOf()
                productC3.intersect(sourceProductC3s).isNotEmpty()
            }
        } else {
            rawEntities
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val productRecommendationHelper: ProductRecommendationHelper,
        private val categoryTreeService: CategoryTreeService,
    ) : SameC3CategoryProductFilterApplier.Factory {
        override fun create(
            audience: Unit,
            data: SameC3CategoryProductFilterApplier.SameC3CategoryProductFilterApplierData,
        ): SameC3CategoryProductFilterApplier {
            return RealSameC3CategoryProductFilterApplier(
                productRecommendationHelper = productRecommendationHelper,
                categoryTreeService = categoryTreeService,
                sourceProductToken = data.sourceProductToken,
            )
        }
    }
}
