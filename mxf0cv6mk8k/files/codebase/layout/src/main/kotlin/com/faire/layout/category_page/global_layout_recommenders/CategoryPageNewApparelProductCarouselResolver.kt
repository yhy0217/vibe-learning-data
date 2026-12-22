package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.Category
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.RequestPaginationData
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MINIMUM_PRODUCT_SIZE = 3
private const val DEFAULT_PAGE_SIZE = 30L

/**
 * Shared, layout-representation-independent data fetch for the apparel new-products carousels on
 * category pages.
 *
 * Resolves the apparel C2/C3 categories from the unfiltered category tree and, for each, fetches the
 * newest products via [ProductsCatNavClient]. Kept free of any layout assembly so the same carousel
 * content can be reused by the recommender(s) that render it without duplicating the fetch.
 */
@Singleton
internal class CategoryPageNewApparelProductCarouselResolver @Inject internal constructor(
    private val categoryTreeService: CategoryTreeService,
    private val apparelPreorderableProductUtils: ApparelPreorderableProductUtils,
    private val productsCatNavClient: ProductsCatNavClient,
) {
    /** One entry per apparel category that has at least [MINIMUM_PRODUCT_SIZE] new products. */
    fun resolveCarousels(productContainerDefinition: ProductContainerDefinition?): List<ApparelNewProductCarousel> {
        val unfilteredTree = categoryTreeService.getUnfilteredTree()
        return getApparelC2C3FromCategoryTree(unfilteredTree).mapNotNull { category ->
            val pathIdentifier = category.pathIdentifier ?: return@mapNotNull null
            val productTokens = productsCatNavClient.search(
                categoryPathIdentifier = pathIdentifier,
                paginationData = RequestPaginationData(1, DEFAULT_PAGE_SIZE),
                returnOnlyNewProducts = true,
                productContainerDefinition = productContainerDefinition,
            ).productTokens

            if (productTokens.size < MINIMUM_PRODUCT_SIZE) return@mapNotNull null

            ApparelNewProductCarousel(
                categoryPathIdentifier = pathIdentifier,
                productTokens = productTokens,
            )
        }
    }

    private fun getApparelC2C3FromCategoryTree(categoryTree: CategoryTree): List<Category> {
        val c2Categories = categoryTree.generalCategories.flatMap { it.subCategories }

        val apparelC2Categories = c2Categories
            .filter { category ->
                category.pathIdentifier != null && apparelPreorderableProductUtils.isApparelPathIdentifier(
                    pathIdentifier = category.pathIdentifier!!,
                )
            }
        val apparelC3Categories = c2Categories
            .asSequence()
            .flatMap { it.subCategories }
            .filter { category ->
                category.pathIdentifier != null && apparelPreorderableProductUtils.isApparelPathIdentifier(
                    pathIdentifier = category.pathIdentifier!!,
                )
            }
            .toList()

        return apparelC2Categories + apparelC3Categories
    }
}

internal data class ApparelNewProductCarousel(
    val categoryPathIdentifier: String,
    val productTokens: List<Token<PRODUCT>>,
)
