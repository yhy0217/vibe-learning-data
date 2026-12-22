package com.faire.layout

import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.KIDS_BABY_BABY_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.KIDS_BABY_KIDS_PATH_IDENTIFIER
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT_PERSONALIZED
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_FOOD_AND_BEV_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_APPAREL_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT_PERSONALIZED
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_FOOD_DRINK_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_APPAREL_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT_PERSONALIZED
import com.faire.layout.DynamicCategoryPageLayoutRankingValuesC1Recommenders.C1_DEFAULT_RECOMMENDERS
import com.faire.layout.DynamicCategoryPageLayoutRankingValuesC1Recommenders.C1_FOOD_DRINK_RECOMMENDERS
import com.faire.layout.DynamicCategoryPageLayoutRankingValuesC2Recommenders.C2_APPAREL_RECOMMENDERS
import com.faire.layout.DynamicCategoryPageLayoutRankingValuesC2Recommenders.C2_DEFAULT_RECOMMENDERS
import com.faire.layout.DynamicCategoryPageLayoutRankingValuesCommonRecommenders.NAM_RETAILER_STORIES_FEATURED_COLLECTIONS_RECOMMENDERS
import com.faire.layout.DynamicCategoryPageLayoutRankingValuesCommonRecommenders.PERSONALIZED_RECOMMENDERS

/**
 *  This object groups all recommenders for category pages to streamline the management of static strings
 *  in configurations for both live and test environments. It is utilized in the setting
 *  'CATEGORY_PAGE_LAYOUT_CONFIGURATION'. Grouping is based on the frequency of combined or individual appearances.
 */

object DynamicCategoryPageLayoutRecommendersRankingValues {
    /***
     *  Each map in the collection represents the configured recommender list at the C1, C2, and C3 levels
     *  for a specific set of path identifiers.
     *  The key in each map corresponds to the category tree level,
     *  and the mapped value represents the recommender list at that level.
     ***/
    val PERSONALIZED_RECOMMENDERS_BY_TREE_LEVEL: Map<Int, List<String>> = mapOf(
        1 to PERSONALIZED_RECOMMENDERS,
        2 to PERSONALIZED_RECOMMENDERS,
        3 to listOf("CategoryPageVisualNavigationRecommender"),
    )

    val APPAREL_RETAILER_SPECIFIC_RECOMMENDERS_BY_TREE_LEVEL: Map<Int, List<String>> = mapOf(
        2 to C2_APPAREL_RECOMMENDERS,
        3 to listOf(
            "CategoryPageVisualNavigationRecommender",
            "CategoryPageNewApparelProductLayoutSduiRecommenderV2",
        ),
    )

    val APPAREL_RETAILER_DEFAULT_RECOMMENDERS_BY_TREE_LEVEL: Map<Int, List<String>> = mapOf(
        1 to C1_DEFAULT_RECOMMENDERS,
        2 to C2_DEFAULT_RECOMMENDERS,
        3 to listOf("CategoryPageVisualNavigationRecommender"),
    )

    // core retailers
    val CORE_RETAILER_DEFAULT_RECOMMENDERS_BY_TREE_LEVEL: Map<Int, List<String>> = mapOf(
        1 to C1_DEFAULT_RECOMMENDERS,
        2 to C2_DEFAULT_RECOMMENDERS,
        3 to listOf("CategoryPageVisualNavigationRecommender"),
    )

    val CORE_RETAILER_APPAREL_RECOMMENDERS_BY_TREE_LEVEL: Map<Int, List<String>> = mapOf(
        2 to C2_APPAREL_RECOMMENDERS,
        3 to listOf(
            "CategoryPageVisualNavigationRecommender",
            "CategoryPageNewApparelProductLayoutSduiRecommenderV2",
        ),
    )

    val FOOD_DRINK_RECOMMENDERS_BY_CATEGORY_LEVEL: Map<Int, List<String>> = mapOf(
        1 to C1_FOOD_DRINK_RECOMMENDERS,
        2 to C2_DEFAULT_RECOMMENDERS,
        3 to listOf("CategoryPageVisualNavigationRecommender"),
    )

    // Caution: Changes to these maps affect production, staging & test configurations.
    // Configuration for category page layout specific to apparel retailers
    val APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION = mapOf(
        // C1 keys
        FOOD_BEVERAGE_PATH_IDENTIFIER to FOOD_DRINK_RECOMMENDERS_BY_CATEGORY_LEVEL.getOrElse(1) { listOf() },
        C1_FOOD_AND_BEV_SPECIFIC to FOOD_DRINK_RECOMMENDERS_BY_CATEGORY_LEVEL.getOrElse(1) { listOf() },
        C1_DEFAULT to APPAREL_RETAILER_DEFAULT_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(1) { listOf() },
        C1_DEFAULT_PERSONALIZED to PERSONALIZED_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(1) { listOf() },
        C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS to NAM_RETAILER_STORIES_FEATURED_COLLECTIONS_RECOMMENDERS,

        // C2 keys
        C2_APPAREL_SPECIFIC to APPAREL_RETAILER_SPECIFIC_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        KIDS_BABY_KIDS_PATH_IDENTIFIER to APPAREL_RETAILER_SPECIFIC_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        KIDS_BABY_BABY_PATH_IDENTIFIER to APPAREL_RETAILER_SPECIFIC_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        C2_FOOD_DRINK_SPECIFIC to FOOD_DRINK_RECOMMENDERS_BY_CATEGORY_LEVEL.getOrElse(2) { listOf() },
        C2_DEFAULT to APPAREL_RETAILER_DEFAULT_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        C2_DEFAULT_PERSONALIZED to PERSONALIZED_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },

        // C3 keys
        C3_APPAREL_SPECIFIC to APPAREL_RETAILER_SPECIFIC_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(3) { listOf() },
        C3_DEFAULT to APPAREL_RETAILER_SPECIFIC_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(3) { listOf() },
        C3_DEFAULT_PERSONALIZED to PERSONALIZED_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(3) { listOf() },
    )

    // Configuration for category page layout specific to core retailers
    val CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION = mapOf(
        // C1 keys
        FOOD_BEVERAGE_PATH_IDENTIFIER to FOOD_DRINK_RECOMMENDERS_BY_CATEGORY_LEVEL.getOrElse(1) { listOf() },
        C1_FOOD_AND_BEV_SPECIFIC to FOOD_DRINK_RECOMMENDERS_BY_CATEGORY_LEVEL.getOrElse(1) { listOf() },
        C1_DEFAULT to CORE_RETAILER_DEFAULT_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(1) { listOf() },
        C1_DEFAULT_PERSONALIZED to PERSONALIZED_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(1) { listOf() },
        C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS to NAM_RETAILER_STORIES_FEATURED_COLLECTIONS_RECOMMENDERS,

        // C2 keys
        C2_APPAREL_SPECIFIC to CORE_RETAILER_APPAREL_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        KIDS_BABY_KIDS_PATH_IDENTIFIER to CORE_RETAILER_APPAREL_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        KIDS_BABY_BABY_PATH_IDENTIFIER to CORE_RETAILER_APPAREL_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        C2_FOOD_DRINK_SPECIFIC to FOOD_DRINK_RECOMMENDERS_BY_CATEGORY_LEVEL.getOrElse(2) { listOf() },
        C2_DEFAULT to CORE_RETAILER_DEFAULT_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },
        C2_DEFAULT_PERSONALIZED to PERSONALIZED_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(2) { listOf() },

        // C3 keys
        C3_APPAREL_SPECIFIC to CORE_RETAILER_APPAREL_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(3) { listOf() },
        C3_DEFAULT to CORE_RETAILER_APPAREL_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(3) { listOf() },
        C3_DEFAULT_PERSONALIZED to PERSONALIZED_RECOMMENDERS_BY_TREE_LEVEL.getOrElse(3) { listOf() },
    )
}
