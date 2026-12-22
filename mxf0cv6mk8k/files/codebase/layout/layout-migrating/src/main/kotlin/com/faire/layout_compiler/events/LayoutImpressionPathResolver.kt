package com.faire.layout_compiler.events

import com.faire.layout_compiler.ComponentDisplayPage

internal object LayoutImpressionPathResolver {
    fun getImpressionBasePathByDisplayPage(displayPage: ComponentDisplayPage): String {
        return when (displayPage) {
            ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN -> "/display-page-unknown"
            ComponentDisplayPage.FIND_SIMILAR_PAGE -> "/find-similar-page"
            ComponentDisplayPage.SEARCH_PAGE -> "/search"
            ComponentDisplayPage.HOMEPAGE -> "/retailer-homepage"
            ComponentDisplayPage.SHOWROOM_PAGE -> "/showroom-page"
            ComponentDisplayPage.FAIRE_MARKET_HOMEPAGE_V2 -> "/retailer-homepage"
            ComponentDisplayPage.CATEGORY_PAGE -> "/category-page-carousels"
            ComponentDisplayPage.DISCOVER_PAGE -> "/discover-page"
            ComponentDisplayPage.BROWSE_LANDING_PAGE -> "/browse-landing-page"
            ComponentDisplayPage.BRAND_PAGE -> "/brand-page-carousels"
            ComponentDisplayPage.SUPPLIERS_PAGE -> "/suppliers-page"
            ComponentDisplayPage.LOGGED_OUT_HOMEPAGE -> "/logged-out-homepage"
            ComponentDisplayPage.PRODUCT_PAGE -> "/product-page-carousels"
            ComponentDisplayPage.SIMILAR_PRODUCTS_PAGE -> "/similar-products-page"
            ComponentDisplayPage.LOGGED_OUT_CATEGORY_PAGE -> "/category-page"
            ComponentDisplayPage.CART_PAGE -> "/cart-page"
            ComponentDisplayPage.CART_DETAILS_PAGE -> "/cart-details-page"
            ComponentDisplayPage.SEE_MORE_PAGE -> "/see-more"
            ComponentDisplayPage.FAIRE_SOURCE_ATC_MINI_SHOP -> "/faire-source-atc-mini-shop"
            ComponentDisplayPage.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL -> "/faire-source-checkout-interstitial"
            ComponentDisplayPage.LOGGED_OUT_STORE_TYPE_PAGE -> "/logged-out-store-type-page"
            ComponentDisplayPage.ORDERS_PAGE -> "/orders-page"
            ComponentDisplayPage.POST_ORDER_CONFIRMATION_PAGE -> "/post-order-confirmation-page"
            ComponentDisplayPage.MY_BRANDS_PAGE -> "/my-brands"
            ComponentDisplayPage.EMPTY_CART -> "/carts/empty-cart"
            ComponentDisplayPage.BROWSE_TAB -> "/browse-tab"
            ComponentDisplayPage.THEMATIC_IDEA_PAGE -> "/thematic-idea-page"
            ComponentDisplayPage.POST_ATC_TOAST -> "/post-atc-toast"
            ComponentDisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE -> "/faire-pay-setup-complete-page"
            ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE -> "/recommendations-landing-page"
            ComponentDisplayPage.STORES_LIKE_YOURS_PAGE -> "/stores-like-yours-page"
        }
    }
}
