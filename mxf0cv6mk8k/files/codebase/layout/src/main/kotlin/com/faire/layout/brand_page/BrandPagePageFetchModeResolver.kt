package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Action
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.LoggingAction

internal object BrandPagePageFetchModeResolver {
    private const val SHOW_MORE_PRODUCTS_CLICK_EVENT = "brand_page-show_more_products-click"

    private val AUTOMATIC = FilterablePaginatedSection.PageFetchMode(
        automatic = FilterablePaginatedSection.PageFetchMode.Automatic(),
    )

    fun resolve(
        isIosApp: Boolean,
        isAndroidApp: Boolean,
        surface: Surface?,
        brandToken: Token<BRAND>,
        isInfiniteScrollEnabled: Boolean = false,
    ): FilterablePaginatedSection.PageFetchMode? {
        if (isInfiniteScrollEnabled) {
            return AUTOMATIC
        }

        return when {
            isIosApp -> when (surface) {
                Surface.LANDING, Surface.CATEGORY_NAVIGATION -> onDemand(brandToken)
                Surface.SEARCH -> AUTOMATIC
                Surface.SURFACE_UNKNOWN, null -> null
            }
            isAndroidApp -> when (surface) {
                Surface.LANDING -> onDemand(brandToken)
                Surface.SEARCH, Surface.CATEGORY_NAVIGATION -> AUTOMATIC
                Surface.SURFACE_UNKNOWN, null -> null
            }
            else -> null
        }
    }

    private fun onDemand(brandToken: Token<BRAND>): FilterablePaginatedSection.PageFetchMode =
        FilterablePaginatedSection.PageFetchMode(
            onDemand = FilterablePaginatedSection.PageFetchMode.OnDemand(
                onButtonPressAction = listOf(
                    Action(
                        logEvent = LoggingAction(
                            eventName = SHOW_MORE_PRODUCTS_CLICK_EVENT,
                            parameters = listOf(brandToken.id),
                        ),
                    ),
                ),
            ),
        )
}
