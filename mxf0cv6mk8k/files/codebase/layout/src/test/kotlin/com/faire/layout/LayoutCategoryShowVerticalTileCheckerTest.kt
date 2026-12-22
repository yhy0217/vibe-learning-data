package com.faire.layout

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTreeNodeMetadata
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class LayoutCategoryShowVerticalTileCheckerTest {

    @Test
    fun `returns true when category showVerticalTile is true`() {
        val category = Category(
            pathIdentifier = "category/path",
            treeNodeMetadata = CategoryTreeNodeMetadata(showVerticalTile = true),
        )
        val checker = LayoutCategoryShowVerticalTileChecker { buildCategoryTree(category) }

        val result = checker.shouldShowVerticalTile("category/path")

        assertThat(result).isTrue()
    }

    @Test
    fun `returns false when category showVerticalTile is false`() {
        val category = Category(
            pathIdentifier = "category/path",
            treeNodeMetadata = CategoryTreeNodeMetadata(showVerticalTile = false),
        )
        val checker = LayoutCategoryShowVerticalTileChecker { buildCategoryTree(category) }

        val result = checker.shouldShowVerticalTile("category/path")

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false when category has no metadata`() {
        val category = Category(pathIdentifier = "category/path")
        val checker = LayoutCategoryShowVerticalTileChecker { buildCategoryTree(category) }

        val result = checker.shouldShowVerticalTile("category/path")

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false when category is not found`() {
        val checker = LayoutCategoryShowVerticalTileChecker { buildCategoryTree() }

        val result = checker.shouldShowVerticalTile("unknown/path")

        assertThat(result).isFalse()
    }

    private fun buildCategoryTree(vararg categories: Category): CategoryTree = CategoryTree(
        localeKey = LocaleKey.ENGLISH,
        generalCategories = categories.toList(),
        personalizedCategoriesProvider = { listOf() },
        name = "test",
    )
}
