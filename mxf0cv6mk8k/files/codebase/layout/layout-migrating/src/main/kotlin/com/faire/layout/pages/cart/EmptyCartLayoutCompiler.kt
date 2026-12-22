package com.faire.layout.pages.cart

import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.CartPageLayoutRequest
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class EmptyCartLayoutCompiler @Inject internal constructor() : LayoutCompiler<CartPageLayoutRequest>(
    displayPage = DisplayPage.EMPTY_CART,
    displayPageType = DisplayPageType.CART_PAGE,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(EmptyCartRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.responsive(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                    xLargeAndAbove = Spacing.L,
                ),
            ) {
                componentGroup(recs.all)
            }
        }
    }
}
