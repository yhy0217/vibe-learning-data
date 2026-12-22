package com.faire.layout_compiler.events

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.events.LayoutImpressionPathResolver.getImpressionBasePathByDisplayPage
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val EXPECTED_PATH_BY_DISPLAY_PAGE = mapOf(
    ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN to "/display-page-unknown",
    ComponentDisplayPage.FIND_SIMILAR_PAGE to "/find-similar-page",
    ComponentDisplayPage.SEARCH_PAGE to "/search",
    ComponentDisplayPage.CATEGORY_PAGE to "/category-page-carousels",
    ComponentDisplayPage.HOMEPAGE to "/retailer-homepage",
    ComponentDisplayPage.SHOWROOM_PAGE to "/showroom-page",
    ComponentDisplayPage.FAIRE_MARKET_HOMEPAGE_V2 to "/retailer-homepage",
    ComponentDisplayPage.CART_PAGE to "/cart-page",
    ComponentDisplayPage.CART_DETAILS_PAGE to "/cart-details-page",
    ComponentDisplayPage.SUPPLIERS_PAGE to "/suppliers-page",
    ComponentDisplayPage.PRODUCT_PAGE to "/product-page-carousels",
    ComponentDisplayPage.SIMILAR_PRODUCTS_PAGE to "/similar-products-page",
    ComponentDisplayPage.DISCOVER_PAGE to "/discover-page",
    ComponentDisplayPage.BROWSE_LANDING_PAGE to "/browse-landing-page",
    ComponentDisplayPage.BRAND_PAGE to "/brand-page-carousels",
    ComponentDisplayPage.LOGGED_OUT_HOMEPAGE to "/logged-out-homepage",
    ComponentDisplayPage.LOGGED_OUT_CATEGORY_PAGE to "/category-page",
    ComponentDisplayPage.SEE_MORE_PAGE to "/see-more",
    ComponentDisplayPage.FAIRE_SOURCE_ATC_MINI_SHOP to "/faire-source-atc-mini-shop",
    ComponentDisplayPage.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL to "/faire-source-checkout-interstitial",
    ComponentDisplayPage.LOGGED_OUT_STORE_TYPE_PAGE to "/logged-out-store-type-page",
    ComponentDisplayPage.ORDERS_PAGE to "/orders-page",
    ComponentDisplayPage.POST_ORDER_CONFIRMATION_PAGE to "/post-order-confirmation-page",
    ComponentDisplayPage.MY_BRANDS_PAGE to "/my-brands",
    ComponentDisplayPage.EMPTY_CART to "/carts/empty-cart",
    ComponentDisplayPage.BROWSE_TAB to "/browse-tab",
    ComponentDisplayPage.THEMATIC_IDEA_PAGE to "/thematic-idea-page",
    ComponentDisplayPage.POST_ATC_TOAST to "/post-atc-toast",
    ComponentDisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE to "/faire-pay-setup-complete-page",
    ComponentDisplayPage.RECOMMENDATIONS_LANDING_PAGE to "/recommendations-landing-page",
    ComponentDisplayPage.STORES_LIKE_YOURS_PAGE to "/stores-like-yours-page",
)

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutImpressionPathResolverTest {
    @Test
    fun `all display pages resolve to impression base paths`() {
        assertThat(ComponentDisplayPage.entries).containsExactlyInAnyOrderElementsOf(EXPECTED_PATH_BY_DISPLAY_PAGE.keys)

        val pathByDisplayPage = ComponentDisplayPage.entries.associateWith(::getImpressionBasePathByDisplayPage)

        assertThat(pathByDisplayPage).isEqualTo(EXPECTED_PATH_BY_DISPLAY_PAGE)
    }
}
