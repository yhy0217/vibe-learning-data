package com.faire.layout.product_page

import com.faire.layout.OnClickEventNames.INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderData

internal object ProductPageInsiderDiscountCarouselSwapResolver {
    fun isInsiderDiscountCarouselPresent(allRecommenderData: List<RecommenderData>): Boolean {
        return allRecommenderData.any { data ->
            data.onClickEventName?.endsWith(INSIDER_DISCOUNT_PRODUCTS_CAROUSEL_SUFFIX) == true &&
                data.type != ComponentType.NO_OP_LAYOUT_ELEMENT
        }
    }
}
