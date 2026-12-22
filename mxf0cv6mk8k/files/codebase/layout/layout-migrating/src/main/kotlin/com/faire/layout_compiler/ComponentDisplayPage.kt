package com.faire.layout_compiler

/**
 * Enum representing display pages for layout components.
 * This is a 1:1 mapping of LayoutElement.DisplayPage non-deprecated values.
 * Used during migration from LayoutElement to newer systems.
 */
enum class ComponentDisplayPage {
    DISPLAY_PAGE_UNKNOWN,
    FIND_SIMILAR_PAGE,
    SEARCH_PAGE,
    CATEGORY_PAGE,
    HOMEPAGE,
    SHOWROOM_PAGE,
    FAIRE_MARKET_HOMEPAGE_V2,
    CART_PAGE,
    SUPPLIERS_PAGE,
    PRODUCT_PAGE,
    SIMILAR_PRODUCTS_PAGE,
    DISCOVER_PAGE,
    BROWSE_LANDING_PAGE,
    BRAND_PAGE,
    LOGGED_OUT_HOMEPAGE,
    LOGGED_OUT_CATEGORY_PAGE,
    SEE_MORE_PAGE,
    FAIRE_SOURCE_ATC_MINI_SHOP,
    FAIRE_SOURCE_CHECKOUT_INTERSTITIAL,
    LOGGED_OUT_STORE_TYPE_PAGE,
    ORDERS_PAGE,
    POST_ORDER_CONFIRMATION_PAGE,
    MY_BRANDS_PAGE,
    EMPTY_CART,
    CART_DETAILS_PAGE,
    BROWSE_TAB,
    THEMATIC_IDEA_PAGE,
    POST_ATC_TOAST,
    FAIRE_PAY_SETUP_COMPLETE_PAGE,
    RECOMMENDATIONS_LANDING_PAGE,
    STORES_LIKE_YOURS_PAGE,
}
