package com.faire.layout.post_atc_toast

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
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class PostAtcToastLayoutCompiler @Inject constructor() : LayoutCompiler<GetPostAtcToastRequest>(
    displayPage = DisplayPage.POST_ATC_TOAST,
    displayPageType = DisplayPageType.POST_ATC_TOAST,
    viewInstanceIdentifier = { it?.brandToken },
    badgeRenderingConfig = { LegacyRenderingConfig.EVALUATE },
    regenerateSyncIfEmpty = false,
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(PostAtcToastRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = false,
                style = null,
                rowSpacing = ResponsiveValue.responsive(
                    mobileAndAbove = Spacing.SPACING_NONE,
                    tabletAndAbove = Spacing.SPACING_NONE,
                    desktopAndAbove = Spacing.SPACING_NONE,
                    xLargeAndAbove = Spacing.SPACING_NONE,
                ),
            ) {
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
        private val DEFAULT_SPACING = ResponsiveSpacing(
            mobileAndAbove = Spacing.SPACING_NONE,
            tabletAndAbove = Spacing.SPACING_NONE,
        )

        // Composite (retailer, brand) identifier keeps any cached recommender_data scoped per pair, so
        // one retailer's recommendations cannot be served to another viewing the same brand. `:` is used
        // because Faire tokens contain `_` as their type-prefix delimiter.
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
