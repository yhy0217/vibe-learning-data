package com.faire.layout.cart

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.PageTemplate.Companion.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.CartDetailsPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
class CartDetailsLayoutCompiler @Inject internal constructor() : LayoutCompiler<CartDetailsPageLayoutRequest>(
    displayPage = DisplayPage.CART_DETAILS_PAGE,
    displayPageType = DisplayPageType.CHECKOUT_BRAND_PAGE,
    viewInstanceIdentifier = { it?.brandToken },
    badgeRenderingConfig = { LegacyRenderingConfig.EVALUATE },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(CartDetailsRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = null,
                rowSpacing = ResponsiveValue.responsive(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                    xLargeAndAbove = Spacing.L,
                ),
            ) {
                numComponentsRequiredForInteractivity = NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
                componentGroup(recs.all)
            }
        }
    }

    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        components.indices.associateWith { i ->
            ComponentSpacingFiller.fillIfUnset(components[i], DEFAULT_SPACING)
        }
    }

    companion object {
        private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

        // Composite (retailer, brand) identifier keeps the Dynamo cache row in
        // `recommender_data` correctly scoped per-pair so one retailer's reorder list
        // cannot be served to another retailer viewing the same brand's cart.
        // Uses `:` because Faire tokens themselves contain `_` (their type-prefix
        // delimiter, e.g. `r_abc…`), so an `_` here would collide with the token body.
        private const val IDENTIFIER_DELIMITER = ":"

        fun buildIdentifier(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): String {
            return "${retailerToken.id}$IDENTIFIER_DELIMITER${brandToken.id}"
        }

        fun parseBrandToken(identifier: String?): Token<BRAND>? {
            return identifier
                ?.substringAfter(IDENTIFIER_DELIMITER, missingDelimiterValue = "")
                ?.takeIf { it.isValidTokenOf(BRAND) }
                ?.toToken<BRAND>()
        }
    }
}
