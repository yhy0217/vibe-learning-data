package com.faire.catalogs.category.service

import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.category.CategoryTreeSetting.MIN_PRODUCT_COUNT_TO_SHOW_MAKER_IN_CATEGORY
import com.faire.category.CategoryTreeSetting.MIN_PRODUCT_PERCENT_TO_SHOW_MAKER_IN_CATEGORY
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.increment
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.max

private const val FEW_ACTIVE_PRODUCTS_THRESHOLD = 10

/** Mirrors backend-taxonomy's UpdateBrandCategoriesJobHandler.computeCategoryNodeData. */
@Singleton
internal class CategoryBrandProductCountCalculator @Inject constructor(
    private val settings: Settings,
) {
    fun computeCategoryNodeProductCounts(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Map<Token<CATEGORY_TREE_NODE>, Long> {
        val taxonomyTypeCounts = ProductQueries.getSellableProductCountsByTaxonomyType(session, brandToken)
        // Denominator must include sellable products with no taxonomy type (the null key).
        val sellableProductCount = taxonomyTypeCounts.values.sum()
        val taxonomyTypeCount = taxonomyTypeCounts.mapNotNull { (type, count) -> type?.let { it to count } }.toMap()
        if (taxonomyTypeCount.isEmpty()) return mapOf()

        val tokenTypeToNodes = CatalogCategoryQueries.getCategoryTreeNodesForTaxonomyTypes(
            session,
            taxonomyTypeCount.keys,
        )

        val categoryNodeProductCount = mutableMapOf<Token<CATEGORY_TREE_NODE>, Long>()
        for ((taxonomyType, productCount) in taxonomyTypeCount) {
            for (node in tokenTypeToNodes[taxonomyType].orEmpty()) {
                categoryNodeProductCount.increment(node.token, productCount)
            }
        }

        val hasFewActiveProducts =
            ProductQueries.countPublishedBrandProducts(session, brandToken) < FEW_ACTIVE_PRODUCTS_THRESHOLD
        val minProductPercent = settings.get(MIN_PRODUCT_PERCENT_TO_SHOW_MAKER_IN_CATEGORY)
        val minProductCount = settings.get(MIN_PRODUCT_COUNT_TO_SHOW_MAKER_IN_CATEGORY)
        val threshold = max(minProductPercent * sellableProductCount / 100L, minProductCount)

        return categoryNodeProductCount.filterValues { count -> hasFewActiveProducts || count >= threshold }
    }
}
