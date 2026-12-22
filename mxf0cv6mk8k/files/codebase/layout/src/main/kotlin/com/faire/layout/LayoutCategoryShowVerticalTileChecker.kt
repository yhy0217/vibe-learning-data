package com.faire.layout

import com.faire.category.CategoryTree
import com.faire.enrichment.products.CategoryShowVerticalTileChecker

internal class LayoutCategoryShowVerticalTileChecker(
    private val treeProvider: () -> CategoryTree,
) : CategoryShowVerticalTileChecker {
    override fun shouldShowVerticalTile(categoryPageIdentifier: String): Boolean {
        return treeProvider()
            .findCategoryByPathIdentifier(categoryPageIdentifier)
            ?.treeNodeMetadata
            ?.showVerticalTile
            ?: false
    }
}
