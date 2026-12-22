package com.faire.layout.ranking.common

import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CategoryNameFetcher @Inject internal constructor(
    private val taxonomyTypeCategoryFetcher: TaxonomyTypeCategoryFetcher,
) {
    fun getCategoryNamesByTaxonomyTypeTokenForProducts(
        products: List<LayoutProduct>,
    ): Map<Token<TAXONOMY_TYPE>, String> {
        return taxonomyTypeCategoryFetcher
            .getCategoryDisplayNamesForTaxonomyTypeIds(
                products
                    .asSequence()
                    .mapNotNullToSet { it.taxonomyTypeToken?.toToken<TAXONOMY_TYPE>() },
            )
            .mapValues { it.value.joinToString(" ") }
    }
}
