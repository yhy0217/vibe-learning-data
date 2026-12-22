package com.faire.layout

/**
 * Landing page layout priorities should be centralized here and ordered from highest to lowest
 * so we can easily reorder them.
 */
object LayoutPriorities {
    const val C2_TO_C3_VISUAL_NAV = Long.MAX_VALUE - 10
    const val C1_TO_C2_VISUAL_NAV = Long.MAX_VALUE - 10
    const val C3_TO_C4_VISUAL_NAV = Long.MAX_VALUE - 10
    const val C4_TO_ATTRIBUTE_NAME_PAGE_VISUAL_NAV = Long.MAX_VALUE - 10
    const val VISUAL_NAV = Long.MAX_VALUE - 10
    const val TOP_BRANDS_IN_REGION = Long.MAX_VALUE - 40
    const val MOST_POPULAR_BRANDS = Long.MAX_VALUE - 60
    const val COLLECTION_BANNER = Long.MAX_VALUE - 60
    const val PERSONALIZED_BANNER = Long.MAX_VALUE - 60
    const val DISCOVER_MORE_CATEGORIES = Long.MAX_VALUE - 65
    const val STORE_PROFILE_BRAND_AND_PRODUCTS_CAROUSEL = Long.MAX_VALUE - 65
    const val NEW_PICKS_FOR_YOU = Long.MAX_VALUE - 70
    const val STYLE_QUIZ_VALUE = Long.MAX_VALUE - 110
    const val STYLE_QUIZ_MAKER = Long.MAX_VALUE - 130
    const val STYLE_QUIZ_STYLE = Long.MAX_VALUE - 155
    const val CART = Long.MAX_VALUE - 200
    const val SHOP_EUROPE_BANNER = Long.MAX_VALUE - 230
    const val STORE_TYPE = Long.MAX_VALUE - 300
    const val FLASH_SALE = Long.MAX_VALUE - 1_000_000L
    const val TRENDING = Long.MAX_VALUE - 1_000_000L
    const val BEST_SELLERS = 1_000_000L
    const val NEW_OR_TOP_IN_CATEGORY = 60L
    const val TRENDING_IN_CATEGORY = 60L
    const val STYLE_QUIZ_CATEGORY_OLD = -1_000_000L

    /**
     * Logged-out store-type page: popular products carousel. Must stay above
     * [LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID] and [LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL]
     * because null priorities sort last in
     * [com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.list].
     */
    const val LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL = 0L

    /**
     * Logged-out store-type page: top-GMV brands grid. Slotted between popular products and the
     * C1→C3 fan carousel so it renders in the intended position even when
     * [com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.list] sorts by priority
     * (null priorities would otherwise fall behind the prioritized cards).
     */
    const val LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID = -500_000L

    /**
     * Logged-out store-type page: C1→C3 fan carousel. Kept below popular products and below
     * [LOGGED_OUT_STORE_TYPE_PAGE_TOP_GMV_BRANDS_GRID].
     */
    const val LOGGED_OUT_STORE_TYPE_PAGE_TOP_C3_CAROUSEL = -1_000_000L
}
