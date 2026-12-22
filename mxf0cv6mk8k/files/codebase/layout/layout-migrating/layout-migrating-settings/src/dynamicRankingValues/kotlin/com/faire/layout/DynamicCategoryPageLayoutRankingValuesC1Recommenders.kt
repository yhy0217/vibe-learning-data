package com.faire.layout

/***
 *  This is an object contains all the names of the C1 recommenders on category pages as enum
 *  to avoid repeating static strings in the configurations for live and test environments.
 *  These values would be contributed to DynamicCategoryPageLayoutRecommendersRankingValues,
 *  which would be used in the configure setting called CATEGORY_PAGE_LAYOUT_CONFIGURATION.
 *  The values are grouped based on how frequently they appear together or appears one or the other.
 ***/
object DynamicCategoryPageLayoutRankingValuesC1Recommenders {

    val C1_DEFAULT_RECOMMENDERS = listOf(
        "CategoryPageVisualNavigationRecommender",
    )

    val C1_FOOD_DRINK_RECOMMENDERS = listOf(
        "CategoryPageVisualNavigationRecommender",
        "CategoryPageBuyFromSamplesSduiRecommenderV2",
        "CategoryPageFoodDrinkSampleBrandsRecommender",
    )
}
