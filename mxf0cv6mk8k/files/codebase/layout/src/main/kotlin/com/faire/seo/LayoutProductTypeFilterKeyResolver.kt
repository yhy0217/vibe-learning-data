package com.faire.seo

import com.faire.category.navigation.NavigationTreeService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.logged_out.category_page.LayoutCategoryProductTypesLoader
import com.faire.search.filters.SearchFilterKeys
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C3_TREE_LEVEL = 3

/**
 * Mirrors `CategoryProductTypeValidator.resolveFilterKeyForCategory` from the monolith. Guarded
 * to C3 categories so non-C3 lookups don't pollute the loader's Redis cache with empty maps.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
internal class LayoutProductTypeFilterKeyResolver @Inject internal constructor(
    private val navigationTreeService: NavigationTreeService,
    private val layoutCategoryProductTypesLoader: LayoutCategoryProductTypesLoader,
) : ProductTypeFilterKeyResolver {
    override fun resolveFilterKeyForCategory(navigationPath: String, productTypeSlug: String): String? {
        val category = navigationTreeService.getTree().findCategoryByNavigationPath(navigationPath)
            ?: return null
        if (category.treeLevel != C3_TREE_LEVEL) return null
        val pathIdentifier = category.pathIdentifier ?: return null
        val groupName = layoutCategoryProductTypesLoader.getSlugsToGroupNames(pathIdentifier)[productTypeSlug.lowercase()]
            ?: return null
        return SearchFilterKeys.TAXONOMY_TYPE_KEY_PREFIX + groupName
    }
}
