package com.faire.layout.orders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.OrdersPageLayoutRequest
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ORDERS_PAGE_CONTAINER_IDENTIFIER = "orders_page"

@Singleton
@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageLayoutCompiler @Inject constructor() : LayoutCompiler<OrdersPageLayoutRequest>(
    displayPage = DisplayPage.ORDERS_PAGE,
    displayPageType = DisplayPageType.SDUI_ORDERS_PAGE,
    containerIdentifier = { ORDERS_PAGE_CONTAINER_IDENTIFIER },
    badgeRenderingConfig = { LegacyRenderingConfig.NO_ELIGIBLE_BADGES },
    regenerateSyncIfEmpty = false,
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(OrdersPageRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.R),
            ) {
                componentGroup(recs.carousel)
            }
        }
    }
}
