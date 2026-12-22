package com.faire.layout

import com.faire.category.CategoryTree
import com.faire.common.UrlFactory
import com.faire.proto.data.Category
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Helper for Showroom page utilities. */
@Singleton
class ShowroomPageHelper @Inject internal constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    /**
     * Get the category page url for a showroom category.
     * The result is a relative path. ie /category/Showroom/subcategory/C2/C3
     */
    fun getShowroomCategoryPageUrl(
        showroomNode: Category,
        navigationTree: CategoryTree,
    ): String? {
        val showroomPathNodes = navigationTree.findPathCategoriesByPathIdentifier(showroomNode.pathIdentifier!!)
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        return urlFactory.getCategoryPageUrl(showroomPathNodes.map { it.urlId!! })?.encodedPath
    }
}
