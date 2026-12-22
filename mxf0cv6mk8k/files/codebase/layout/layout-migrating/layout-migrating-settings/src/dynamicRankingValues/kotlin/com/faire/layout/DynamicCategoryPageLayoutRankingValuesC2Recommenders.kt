package com.faire.layout

/***
 *  This is an object contains all the names of the C2 recommenders on category pages as enum
 *  to avoid repeating static strings in the configurations for live and test environments.
 *  These values would be contributed to DynamicCategoryPageLayoutRecommendersRankingValues,
 *  which would be used in the configure setting called CATEGORY_PAGE_LAYOUT_CONFIGURATION.
 *  The values are grouped based on how frequently they appear together or appears one or the other.
 ***/
internal object DynamicCategoryPageLayoutRankingValuesC2Recommenders {
    private val C2_SHOWROOM_TITLE_AND_C2TOC3_VIS_NAV = listOf(
        "CategoryPageShowroomC2TitleLayoutRecommender",
        "CategoryPageVisualNavigationRecommender",
    )

    private val C2_LOGGED_IN_TOP_BRANDS_IN_REGION_AND_NEW_APPAREL = listOf(
        "CategoryPageNewApparelProductLayoutSduiRecommenderV2",
    )

    // apparel retailers and core retailers share the same set of recommenders
    val C2_APPAREL_RECOMMENDERS = C2_SHOWROOM_TITLE_AND_C2TOC3_VIS_NAV +
        C2_LOGGED_IN_TOP_BRANDS_IN_REGION_AND_NEW_APPAREL

    val C2_DEFAULT_RECOMMENDERS = listOf(
        "CategoryPageVisualNavigationRecommender",
    )
}
