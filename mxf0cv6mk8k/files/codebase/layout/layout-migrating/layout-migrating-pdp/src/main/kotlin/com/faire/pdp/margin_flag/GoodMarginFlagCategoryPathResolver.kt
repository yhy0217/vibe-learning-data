package com.faire.pdp.margin_flag

import com.faire.category.CategoryTreeService
import com.faire.category.TaxonomyTypeCategoryNameFetcher
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C3_TREE_LEVEL = 3

/**
 * Resolves the `category_path` key of the good margin flag category medians for a product: its PDP breadcrumb C3. The
 * breadcrumb comes from the categories its taxonomy type maps to, the same source as the product schema breadcrumb.
 */
@Singleton
internal class GoodMarginFlagCategoryPathResolver @Inject constructor(
    private val categoryTreeService: CategoryTreeService,
    private val taxonomyTypeCategoryNameFetcher: TaxonomyTypeCategoryNameFetcher,
) {
    fun resolve(taxonomyTypeToken: Token<TAXONOMY_TYPE>): String? {
        val breadcrumbPathIdentifiers = taxonomyTypeCategoryNameFetcher
            .getCategoryPathIdentifiers(listOf(taxonomyTypeToken.id))[taxonomyTypeToken.id]
            ?: return null
        return BreadcrumbC3CategoryPathSelector.select(
            breadcrumbPathIdentifiers = breadcrumbPathIdentifiers,
            c3PathIdentifiers = categoryTreeService.getDefaultTree().generalCategoryPathIdentifiersAtTreeLevel(C3_TREE_LEVEL),
        )
    }
}
