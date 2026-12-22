package com.faire.layout.recommendations

import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutRecommendationSurface

private const val LAYOUT_V3_RECOMMENDATIONS_SECTION_IMPRESSION_PATH = "layout-v3-recommendations-section"
private const val ORDERS_LAYOUT_RECOMMENDATIONS_VIEW_INSTANCE_IDENTIFIER = "layout_recommendations_orders"
private const val CARTS_LAYOUT_RECOMMENDATIONS_VIEW_INSTANCE_IDENTIFIER = "layout_recommendations_carts"
private const val POST_ORDER_CONFIRMATION_LAYOUT_RECOMMENDATIONS_VIEW_INSTANCE_IDENTIFIER =
    "layout_recommendations_post_order_confirmation"

/**
 * Tile host, view logging, and product-impression wiring for [LayoutRecommendationSurface].
 * Add branches when new surfaces (e.g. cart) use this endpoint.
 */
internal data class LayoutRecommendationHostContext(
    val componentDisplayPage: ComponentDisplayPage,
    val viewDisplayPageType: DisplayPageType,
    val viewInstanceIdentifier: String,
    val impressionPath: String,
    val recentlyViewedOnClickComponentName: String,
    val ideasForYouOnClickComponentName: String,
)

internal object LayoutRecommendationHostContexts {
    fun forSurface(surface: LayoutRecommendationSurface): LayoutRecommendationHostContext? {
        return when (surface) {
            LayoutRecommendationSurface.ORDERS -> LayoutRecommendationHostContext(
                componentDisplayPage = ComponentDisplayPage.ORDERS_PAGE,
                viewDisplayPageType = DisplayPageType.SDUI_ORDERS_PAGE,
                viewInstanceIdentifier = ORDERS_LAYOUT_RECOMMENDATIONS_VIEW_INSTANCE_IDENTIFIER,
                impressionPath = LAYOUT_V3_RECOMMENDATIONS_SECTION_IMPRESSION_PATH,
                recentlyViewedOnClickComponentName =
                OnClickEventNames.ORDERS_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL,
                ideasForYouOnClickComponentName =
                OnClickEventNames.ORDERS_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL,
            )
            LayoutRecommendationSurface.CARTS -> LayoutRecommendationHostContext(
                componentDisplayPage = ComponentDisplayPage.CART_PAGE,
                viewDisplayPageType = DisplayPageType.CART_PAGE,
                viewInstanceIdentifier = CARTS_LAYOUT_RECOMMENDATIONS_VIEW_INSTANCE_IDENTIFIER,
                impressionPath = LAYOUT_V3_RECOMMENDATIONS_SECTION_IMPRESSION_PATH,
                recentlyViewedOnClickComponentName =
                OnClickEventNames.CART_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL,
                ideasForYouOnClickComponentName =
                OnClickEventNames.CART_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL,
            )
            LayoutRecommendationSurface.POST_ORDER_CONFIRMATION -> LayoutRecommendationHostContext(
                componentDisplayPage = ComponentDisplayPage.POST_ORDER_CONFIRMATION_PAGE,
                viewDisplayPageType = DisplayPageType.SDUI_POST_ORDER_CONFIRMATION_PAGE,
                viewInstanceIdentifier = POST_ORDER_CONFIRMATION_LAYOUT_RECOMMENDATIONS_VIEW_INSTANCE_IDENTIFIER,
                impressionPath = LAYOUT_V3_RECOMMENDATIONS_SECTION_IMPRESSION_PATH,
                recentlyViewedOnClickComponentName =
                OnClickEventNames.POST_ORDER_CONFIRMATION_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL,
                ideasForYouOnClickComponentName =
                OnClickEventNames.POST_ORDER_CONFIRMATION_PAGE_IDEAS_FOR_YOU_PRODUCTS_CAROUSEL,
            )
            LayoutRecommendationSurface.LAYOUT_RECOMMENDATION_SURFACE_UNKNOWN -> null
        }
    }
}
