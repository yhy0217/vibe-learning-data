package com.faire.layout.category_page

import com.faire.api.ApiException.Companion.badRequest
import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CategoryPageLayoutRequestNormalizer
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridRequestNormalizer @Inject internal constructor(
    private val supportedCatNavFilterKeyFactory: SupportedCatNavFilterKeyFactory,
    private val categoryPageLayoutRequestNormalizer: CategoryPageLayoutRequestNormalizer,
) {
    fun normalize(
        request: GetSDUIFilteredComponentsRequest,
        navigationTree: CategoryTree,
    ): CategoryPageLayoutRequest? {
        val navigationPath = request.pageIdentifier?.categoryPage?.navigationPath
        if (navigationPath.isNullOrBlank()) return null

        // Brand-based categories skip validation to match v2/search/brands behavior.
        val isProductBased = navigationTree.findCategoryByPathIdentifier(navigationPath)?.isProductBased == true
        if (isProductBased) {
            for (filterKey in request.filterKeys) {
                try {
                    supportedCatNavFilterKeyFactory.getSupportedCatNavFilterKey(filterKey)
                } catch (e: IllegalArgumentException) {
                    throw badRequest(e.message)
                }
            }
        }

        return categoryPageLayoutRequestNormalizer.normalize(
            request = CategoryPageLayoutRequest(
                pathIdentifier = navigationPath,
                filterKeys = request.filterKeys,
                pageType = null,
                returnRetrievalAndRankingDebugInfo = request.returnDebugInfo,
            ),
            getNavigationTree = { navigationTree },
        )
    }
}
