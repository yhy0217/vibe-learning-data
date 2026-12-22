package com.faire.layout.pages.cart

import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.CartPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

@Singleton
class CartPageLayoutCompiler @Inject internal constructor() : LayoutCompiler<CartPageLayoutRequest>(
    displayPage = DisplayPage.CART_PAGE,
    displayPageType = DisplayPageType.CART_PAGE,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val isWeb = context.platform == LayoutElement.Platform.WEB
        return pageTemplate(CartPageRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = null,
                rowSpacing = ResponsiveValue.responsive(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                    xLargeAndAbove = Spacing.L,
                ),
            ) {
                if (isWeb) {
                    componentGroup(recs.productsYouMayLike)
                    componentGroup(recs.recentlyViewed)
                } else {
                    componentGroup(recs.recentlyViewed)
                    componentGroup(recs.productsYouMayLike)
                }
            }
        }
    }

    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        components.indices.associateWith { i ->
            ComponentSpacingFiller.fillIfUnset(components[i], DEFAULT_SPACING)
        }
    }
}
