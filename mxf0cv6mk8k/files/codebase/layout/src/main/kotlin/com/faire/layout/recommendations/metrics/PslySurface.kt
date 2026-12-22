package com.faire.layout.recommendations.metrics

import com.faire.proto.data.LayoutElement.DisplayPage

internal enum class PslySurface {
    PRODUCT_PAGE,
    BRAND_PAGE,
    SEE_MORE,
    OTHER,
    ;

    companion object {
        fun from(displayPage: DisplayPage): PslySurface = when {
            displayPage == DisplayPage.PRODUCT_PAGE -> PRODUCT_PAGE
            displayPage == DisplayPage.BRAND_PAGE -> BRAND_PAGE
            else -> OTHER
        }
    }
}
