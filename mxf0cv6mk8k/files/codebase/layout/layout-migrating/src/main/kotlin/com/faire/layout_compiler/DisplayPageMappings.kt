package com.faire.layout_compiler

import com.faire.proto.data.LayoutElement.DisplayPage

/**
 * Maps old DisplayPage to new ComponentDisplayPage.
 * 1:1 mapping for all non-deprecated values.
 */
fun DisplayPage.toComponentDisplayPage(): ComponentDisplayPage = when (this) {
    DisplayPage.DISPLAY_PAGE_UNKNOWN -> ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN
    DisplayPage.CATEGORY_PAGE -> ComponentDisplayPage.CATEGORY_PAGE
    DisplayPage.HOMEPAGE -> ComponentDisplayPage.HOMEPAGE
    DisplayPage.SHOWROOM_PAGE -> ComponentDisplayPage.SHOWROOM_PAGE
    DisplayPage.FAIRE_MARKET_HOMEPAGE_V2 -> ComponentDisplayPage.FAIRE_MARKET_HOMEPAGE_V2
    DisplayPage.CART_PAGE -> ComponentDisplayPage.CART_PAGE
    DisplayPage.SUPPLIERS_PAGE -> ComponentDisplayPage.SUPPLIERS_PAGE
    DisplayPage.PRODUCT_PAGE -> ComponentDisplayPage.PRODUCT_PAGE
    DisplayPage.SIMILAR_PRODUCTS_PAGE -> ComponentDisplayPage.SIMILAR_PRODUCTS_PAGE
    DisplayPage.DISCOVER_PAGE -> ComponentDisplayPage.DISCOVER_PAGE
    DisplayPage.BROWSE_LANDING_PAGE -> ComponentDisplayPage.BROWSE_LANDING_PAGE
    DisplayPage.BRAND_PAGE -> ComponentDisplayPage.BRAND_PAGE
    DisplayPage.LOGGED_OUT_HOMEPAGE -> ComponentDisplayPage.LOGGED_OUT_HOMEPAGE
    DisplayPage.LOGGED_OUT_CATEGORY_PAGE -> ComponentDisplayPage.LOGGED_OUT_CATEGORY_PAGE
    DisplayPage.SEE_MORE_PAGE -> ComponentDisplayPage.SEE_MORE_PAGE
    DisplayPage.FAIRE_SOURCE_ATC_MINI_SHOP -> ComponentDisplayPage.FAIRE_SOURCE_ATC_MINI_SHOP
    DisplayPage.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL -> ComponentDisplayPage.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL
    DisplayPage.LOGGED_OUT_STORE_TYPE_PAGE -> ComponentDisplayPage.LOGGED_OUT_STORE_TYPE_PAGE
    DisplayPage.ORDERS_PAGE -> ComponentDisplayPage.ORDERS_PAGE
    DisplayPage.POST_ORDER_CONFIRMATION_PAGE -> ComponentDisplayPage.POST_ORDER_CONFIRMATION_PAGE
    DisplayPage.MY_BRANDS_PAGE -> ComponentDisplayPage.MY_BRANDS_PAGE
    DisplayPage.EMPTY_CART -> ComponentDisplayPage.EMPTY_CART
    DisplayPage.CART_DETAILS_PAGE -> ComponentDisplayPage.CART_DETAILS_PAGE
    DisplayPage.BROWSE_TAB -> ComponentDisplayPage.BROWSE_TAB
    DisplayPage.THEMATIC_IDEA_PAGE -> ComponentDisplayPage.THEMATIC_IDEA_PAGE
    DisplayPage.POST_ATC_TOAST -> ComponentDisplayPage.POST_ATC_TOAST
    DisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE -> ComponentDisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE
    DisplayPage.STORES_LIKE_YOURS_PAGE -> ComponentDisplayPage.STORES_LIKE_YOURS_PAGE
}

/**
 * Maps new ComponentDisplayPage back to old DisplayPage.
 * 1:1 mapping for all values.
 */
fun ComponentDisplayPage.toOld(): DisplayPage = when (this) {
    ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN -> DisplayPage.DISPLAY_PAGE_UNKNOWN
    ComponentDisplayPage.FIND_SIMILAR_PAGE -> DisplayPage.DISPLAY_PAGE_UNKNOWN
    ComponentDisplayPage.SEARCH_PAGE -> DisplayPage.DISPLAY_PAGE_UNKNOWN
    ComponentDisplayPage.CATEGORY_PAGE -> DisplayPage.CATEGORY_PAGE
    ComponentDisplayPage.HOMEPAGE -> DisplayPage.HOMEPAGE
    ComponentDisplayPage.SHOWROOM_PAGE -> DisplayPage.SHOWROOM_PAGE
    ComponentDisplayPage.FAIRE_MARKET_HOMEPAGE_V2 -> DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
    ComponentDisplayPage.CART_PAGE -> DisplayPage.CART_PAGE
    ComponentDisplayPage.SUPPLIERS_PAGE -> DisplayPage.SUPPLIERS_PAGE
    ComponentDisplayPage.PRODUCT_PAGE -> DisplayPage.PRODUCT_PAGE
    ComponentDisplayPage.SIMILAR_PRODUCTS_PAGE -> DisplayPage.SIMILAR_PRODUCTS_PAGE
    ComponentDisplayPage.DISCOVER_PAGE -> DisplayPage.DISCOVER_PAGE
    ComponentDisplayPage.BROWSE_LANDING_PAGE -> DisplayPage.BROWSE_LANDING_PAGE
    ComponentDisplayPage.BRAND_PAGE -> DisplayPage.BRAND_PAGE
    ComponentDisplayPage.LOGGED_OUT_HOMEPAGE -> DisplayPage.LOGGED_OUT_HOMEPAGE
    ComponentDisplayPage.LOGGED_OUT_CATEGORY_PAGE -> DisplayPage.LOGGED_OUT_CATEGORY_PAGE
    ComponentDisplayPage.SEE_MORE_PAGE -> DisplayPage.SEE_MORE_PAGE
    ComponentDisplayPage.FAIRE_SOURCE_ATC_MINI_SHOP -> DisplayPage.FAIRE_SOURCE_ATC_MINI_SHOP
    ComponentDisplayPage.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL -> DisplayPage.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL
    ComponentDisplayPage.LOGGED_OUT_STORE_TYPE_PAGE -> DisplayPage.LOGGED_OUT_STORE_TYPE_PAGE
    ComponentDisplayPage.ORDERS_PAGE -> DisplayPage.ORDERS_PAGE
    ComponentDisplayPage.POST_ORDER_CONFIRMATION_PAGE -> DisplayPage.POST_ORDER_CONFIRMATION_PAGE
    ComponentDisplayPage.MY_BRANDS_PAGE -> DisplayPage.MY_BRANDS_PAGE
    ComponentDisplayPage.EMPTY_CART -> DisplayPage.EMPTY_CART
    ComponentDisplayPage.CART_DETAILS_PAGE -> DisplayPage.CART_DETAILS_PAGE
    ComponentDisplayPage.BROWSE_TAB -> DisplayPage.BROWSE_TAB
    ComponentDisplayPage.THEMATIC_IDEA_PAGE -> DisplayPage.THEMATIC_IDEA_PAGE
    ComponentDisplayPage.POST_ATC_TOAST -> DisplayPage.POST_ATC_TOAST
    ComponentDisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE -> DisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE
    ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE -> DisplayPage.DISPLAY_PAGE_UNKNOWN
    ComponentDisplayPage.STORES_LIKE_YOURS_PAGE -> DisplayPage.STORES_LIKE_YOURS_PAGE
}
