package com.faire.layout.category_page.global_layout_recommenders

import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageBuyFromSamplesSduiRecommenderV2
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageFoodDrinkSampleBrandsRecommender
import com.faire.layout_compiler.ComponentType.MID_PRICE_POINT_PLUS_PAGE_TITLE
import com.faire.layout_compiler.RecommenderData

// Recommenders that occupy a top placement on the category page. Keyed by recommenderClassName,
// which is on the base RecommenderData interface (so it works for SDUI siblings, unlike placement)
// and is stable per request (so it matches recommenders whose onClickEventName is built dynamically).
private val conflictingTopPlacementRecommenderClassNames = setOf(
    CategoryPageVisualNavigationRecommender::class.java.simpleName,
    CategoryPageBuyFromSamplesSduiRecommenderV2::class.java.simpleName,
    CategoryPageFoodDrinkSampleBrandsRecommender::class.java.simpleName,
    CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender::class.java.simpleName,
    InsiderShoppingPageUpsellBannerRecommender::class.java.simpleName,
)

// Showroom component types suppress this carousel regardless of which recommender emits them.
private val showroomLayoutsOnCategoryPage = setOf(
    MID_PRICE_POINT_PLUS_PAGE_TITLE,
)

/**
 * Cross-recommender suppression rule for the apparel new-products carousel: it is hidden whenever a
 * sibling recommender occupies a top placement on the page (by class name), or any sibling emits a
 * showroom component type. Inspecting the base [RecommenderData] fields keeps the rule working for
 * both LayoutElement-based and native-SDUI siblings, and lets the recommender(s) that render the
 * carousel apply identical logic.
 */
internal object CategoryPageNewApparelProductConflictRules {
    fun isSuppressedByConflictingSibling(allRecommenderData: List<RecommenderData>): Boolean {
        return allRecommenderData.any {
            it.recommenderClassName in conflictingTopPlacementRecommenderClassNames ||
                it.type in showroomLayoutsOnCategoryPage
        }
    }
}
