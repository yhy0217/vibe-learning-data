package com.faire.layout.category_page.utils

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT
import com.faire.category.CategoryPathIdentifiers.FLASH_DEALS
import com.faire.category.CategoryPathIdentifiers.NEW_ARRIVALS
import com.faire.category.CategoryPathIdentifiers.NEW_BRANDS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryTree
import com.faire.category.navigation.CachedNavigationTreeNodesProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.data_providers.TrendingC2sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.Companion.DEFAULT_RETAILER_TOKEN
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey
import com.faire.recommendations.fromLayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val VISUAL_NAV_MERCHANDISING_IDENTIFIERS = setOf(
    ALL_BRANDS,
    BESTSELLERS,
    ECO_FRIENDLY_PRODUCTS,
    EVERGREEN_GIFT,
    NEW_ARRIVALS,
    NEW_BRANDS,
    NEW_PRODUCTS,
    SHOWROOM,
)

@Singleton
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class CategoryPageVisualNavigationUtils @Inject internal constructor(
    private val categoryRecommendationHelper: CategoryRecommendationHelper,
    private val trendingC2sByC1DynamoBackendDataProvider: TrendingC2sByC1DynamoBackendDataProvider,
    private val trendingC3sByC2DynamoBackedDataProvider: TrendingC3sByC2DynamoBackedDataProvider,
    private val navigationTreeNodesProvider: CachedNavigationTreeNodesProvider,
) {
    private fun getTrendingC2sByC1(
        retailerToken: String,
        pathIdentifier: String,
    ): List<String> {
        return getTrendingTaxonomyChildNodesDefault(
            retailerToken = retailerToken,
            pathIdentifier = pathIdentifier,
            trendingChildNodeDynamoBackendDataProvider = trendingC2sByC1DynamoBackendDataProvider,
        )
    }

    private fun getTrendingC3sByC2(
        retailerToken: String,
        pathIdentifier: String,
    ): List<String> {
        return trendingC3sByC2DynamoBackedDataProvider.getTrendingC3sByC2WithoutFiltering(
            retailerToken = retailerToken,
            pathIdentifier = pathIdentifier,
        )
    }

    /** Given a retailer and a node path id, returns the
     * path ids this node's category page should show visual navigation to
     */
    fun getVisualNavigationTargetPathIds(
        retailerToken: String,
        pathIdentifier: String,
        navigationTree: CategoryTree,
        retailer: LayoutRetailer,
    ): List<String> {
        val pathCategories = navigationTree.findPathCategoriesByPathIdentifier(pathIdentifier)
        if (pathCategories.isEmpty()) return listOf()

        val isRootLevel = pathCategories.size == 1
        val rootSegment = pathCategories.first().pathIdentifier ?: pathIdentifier
        val lastSegment = pathIdentifier.substringAfterLast("|", pathIdentifier)

        return when {
            // Sale hub: unique FLASH_DEALS-first behavior
            pathIdentifier.startsWith(SALE) ->
                rankSaleHubSubcategories(pathIdentifier, navigationTree, retailer, categoryRecommendationHelper)
            // Merchandising hub or any descendant (e.g. bestsellers, showroom|women, new_brands|jewelry)
            rootSegment in VISUAL_NAV_MERCHANDISING_IDENTIFIERS ->
                rankAllSubcategories(pathIdentifier, navigationTree, retailer, categoryRecommendationHelper)
            // Theme leaf under a taxonomy tree (e.g. women|bestsellers, home_living|bath|new_arrivals)
            !isRootLevel && lastSegment in VISUAL_NAV_MERCHANDISING_IDENTIFIERS ->
                rankSiblingsChildrenWithSameTheme(pathIdentifier, navigationTree, retailer, categoryRecommendationHelper)
            // Taxonomy C1: any root-level category not a hub or sale
            isRootLevel ->
                rankAllTaxonomyBasedChildrenAndNavigationChildrenByList(
                    pathIdentifier = pathIdentifier,
                    navigationTree = navigationTree,
                    trendingChildNodes = getTrendingC2sByC1(retailerToken, pathIdentifier),
                )
            // Taxonomy C2+
            else ->
                rankAllTaxonomyBasedChildrenAndNavigationChildrenByList(
                    pathIdentifier = pathIdentifier,
                    navigationTree = navigationTree,
                    trendingChildNodes = getTrendingC3sByC2(retailerToken, pathIdentifier),
                )
        }
    }

    /** Returns all the node path ids whose category page should have a visual navigation carousel */
    fun getPathIdsWithVisualNavigationCarousel(): List<String> {
        val nodesByParentPathId = navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(LocaleKey.ENGLISH)
            ?: mapOf()
        val nodesWithChildren = nodesByParentPathId.keys - ""
        val merchandisingThemeLeafNodes = nodesByParentPathId.values
            .asSequence()
            .flatten()
            .mapNotNull { it.pathIdentifier }
            .filter { pathId ->
                pathId !in nodesWithChildren && VISUAL_NAV_MERCHANDISING_IDENTIFIERS.any { pathId.contains(it) }
            }
            .toList()
        return (nodesWithChildren.toList() + merchandisingThemeLeafNodes).distinct()
    }

    private fun getTrendingTaxonomyChildNodesDefault(
        retailerToken: String,
        pathIdentifier: String,
        trendingChildNodeDynamoBackendDataProvider: TrendingCategoriesDynamoBackendDataProvider,
    ): List<String> {
        val categoriesMap = trendingChildNodeDynamoBackendDataProvider.getForRetailer(
            retailerToken = retailerToken,
            categories = listOf(pathIdentifier),
        )

        return categoriesMap[
            RetailerCategoryKey(
                retailerToken = retailerToken,
                categoryPage = pathIdentifier,
            ),
        ] ?: categoriesMap[
            RetailerCategoryKey(
                retailerToken = DEFAULT_RETAILER_TOKEN,
                categoryPage = pathIdentifier,
            ),
        ] ?: listOf()
    }

    private fun rankAllSubcategories(
        pathIdentifier: String,
        navigationTree: CategoryTree,
        retailer: LayoutRetailer,
        categoryRecommendationHelper: CategoryRecommendationHelper,
    ): List<String> {
        val category = navigationTree.findCategoryByPathIdentifier(pathIdentifier) ?: return listOf()

        return categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
            categories = category.subCategories,
            retailer = getRecommenderRetailer(retailer),
            sourceName = this::class.simpleName!!,
            useV2 = true,
            categoryTree = navigationTree,
        ) { category.subCategories }.mapNotNull { it.pathIdentifier }
    }

    private fun rankSiblingsChildrenWithSameTheme(
        pathIdentifier: String,
        navigationTree: CategoryTree,
        retailer: LayoutRetailer,
        categoryRecommendationHelper: CategoryRecommendationHelper,
    ): List<String> {
        // The theme leaf's anchor (its direct parent, at any tree level) should direct to the same
        // theme one level below each of the anchor's PRODUCT taxonomy siblings.
        // Example: Home Decor|Bestsellers should have visual nav to Home Decor|Bath|Bestsellers, and
        // this holds at any depth: Home Decor|Bath|Shoes|Bestsellers should direct to
        // Home Decor|Bath|Shoes|Sneakers|Bestsellers.
        val categoryTheme = pathIdentifier.split("|").last()
        if (categoryTheme == "") return listOf()

        val anchorCategory = navigationTree.findPathCategoriesByPathIdentifier(pathIdentifier).dropLast(1).last()
        val themeCategories = anchorCategory.subCategories.filter { it.type == Category.Type.PRODUCT }.mapNotNull { subCategory ->
            subCategory.subCategories.singleOrNull { it.pathIdentifier?.endsWith(categoryTheme) == true }
        }

        return categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
            categories = themeCategories,
            retailer = getRecommenderRetailer(retailer),
            sourceName = this::class.simpleName!!,
            useV2 = true,
            categoryTree = navigationTree,
        ) { themeCategories }.mapNotNull { it.pathIdentifier }
    }

    private fun rankAllTaxonomyBasedChildrenAndNavigationChildrenByList(
        pathIdentifier: String,
        navigationTree: CategoryTree,
        trendingChildNodes: List<String>,
    ): List<String> {
        // Visual nav in taxonomy-based C1/2: node|bestsellers, node|new_arrivals + ranked taxonomy-based node|subnode
        val category = navigationTree.findCategoryByPathIdentifier(pathIdentifier) ?: return listOf()

        val sortedListOfAllowedNavigationPaths = listOf(
            "$pathIdentifier|$BESTSELLERS",
            "$pathIdentifier|$NEW_PRODUCTS",
            "$pathIdentifier|$NEW_ARRIVALS",
        )
        val sortOrderMap = (sortedListOfAllowedNavigationPaths + trendingChildNodes)
            .mapIndexed { index, pathId -> pathId to index }
            .toMap()

        return category.subCategories
            .asSequence()
            .filter { subCategory ->
                (subCategory.isProductBased == true || subCategory.pathIdentifier in sortedListOfAllowedNavigationPaths) &&
                    // We don't want to include ecofriendly nodes in the list and this is the easiest way to exclude them
                    subCategory.pathIdentifier?.contains(ECO_FRIENDLY_PRODUCTS) != true
            }
            .mapNotNull { it.pathIdentifier }
            // Taxonomy nodes (e.g. future preorder seasons) can exist ahead of any products being
            // listed under them; the retailer's navigation tree is already filtered by
            // NavigationCriteriaEvaluators (e.g. product count, active season) so only show a
            // tile/chip for a subcategory the retailer's tree actually considers visible.
            .filter { pathId -> navigationTree.hasPathIdentifier(pathId) }
            .sortedBy { sortOrderMap[it] ?: Int.MAX_VALUE }
            .toList()
    }

    private fun rankSaleHubSubcategories(
        pathIdentifier: String,
        navigationTree: CategoryTree,
        retailer: LayoutRetailer,
        categoryRecommendationHelper: CategoryRecommendationHelper,
    ): List<String> {
        val category = navigationTree.findCategoryByPathIdentifier(pathIdentifier) ?: return listOf()

        val (flashDeals, otherCategories) = category.subCategories.partition {
            it.pathIdentifier?.endsWith(FLASH_DEALS) == true
        }
        return listOfNotNull(flashDeals.firstOrNull()?.pathIdentifier) +
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = otherCategories,
                retailer = getRecommenderRetailer(retailer),
                sourceName = this::class.simpleName!!,
                useV2 = true,
                categoryTree = navigationTree,
            ) { category.subCategories }.mapNotNull { it.pathIdentifier }
    }

    private fun getRecommenderRetailer(retailer: LayoutRetailer): RecommenderRetailer {
        return RecommenderRetailer.fromLayoutRetailer(retailer)
    }
}
