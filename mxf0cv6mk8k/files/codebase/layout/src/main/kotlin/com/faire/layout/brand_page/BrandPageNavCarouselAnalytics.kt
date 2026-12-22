package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Action
import com.faire.proto.data.LoggingAction

@TagProductArea(ProductArea.BRAND_PAGE)
internal object BrandPageNavCarouselAnalytics {
    const val CATEGORY_FILTER_CLICK_EVENT = "brand_marketplace-apply_product_category_filter-click"
    const val SOURCE_SHORTCUT = "shortcut"

    fun clickAction(brandToken: Token<BRAND>, nodeKey: String): Action = Action(
        logEvent = LoggingAction(
            eventName = CATEGORY_FILTER_CLICK_EVENT,
            parameters = listOf(brandToken.id, nodeKey, SOURCE_SHORTCUT),
        ),
    )
}
