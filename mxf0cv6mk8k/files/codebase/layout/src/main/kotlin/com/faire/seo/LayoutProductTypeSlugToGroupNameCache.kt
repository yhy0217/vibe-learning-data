package com.faire.seo

import com.faire.category.navigation.NavigationTreeService
import com.faire.layout.logged_out.category_page.LayoutCategoryProductTypesLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val C3_TREE_LEVEL = 3

@Singleton
internal class LayoutProductTypeSlugToGroupNameCache @Inject internal constructor(
    private val layoutCategoryProductTypesLoader: LayoutCategoryProductTypesLoader,
    private val navigationTreeService: NavigationTreeService,
) : ProductTypeSlugToGroupNameCache {
    override fun getSlugsToGroupNames(c3PathIdentifier: String): Map<String, String> {
        val category = navigationTreeService.getTree().findCategoryByPathIdentifier(c3PathIdentifier)
        if (category?.treeLevel != C3_TREE_LEVEL) {
            return mapOf()
        }
        return layoutCategoryProductTypesLoader.getSlugsToGroupNames(c3PathIdentifier)
    }
}
