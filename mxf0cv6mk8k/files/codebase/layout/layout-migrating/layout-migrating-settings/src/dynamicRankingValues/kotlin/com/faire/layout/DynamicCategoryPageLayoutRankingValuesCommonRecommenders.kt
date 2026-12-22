package com.faire.layout

/***
 *  This is an object contains all the names of the C1 recommenders on category pages as enum
 *  to avoid repeating static strings in the configurations for live and test environments.
 *  These values would be contributed to DynamicCategoryPageLayoutRecommendersRankingValues,
 *  which would be used in the configure setting called CATEGORY_PAGE_LAYOUT_CONFIGURATION.
 *  The values are grouped based on how frequently they appear together or appears one or the other.
 ***/
object DynamicCategoryPageLayoutRankingValuesCommonRecommenders {
    internal val PERSONALIZED_RECOMMENDERS = listOf("CategoryPageVisualNavigationRecommender")

    val NAM_RETAILER_STORIES_FEATURED_COLLECTIONS_RECOMMENDERS: List<String> = listOf(
        // keeping temporarily until we deploy the new producer recommender equivalent
        "CategoryPageFeaturedNAMCollectionsBannerSduiRecommender",
        "CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender",
    )
}
