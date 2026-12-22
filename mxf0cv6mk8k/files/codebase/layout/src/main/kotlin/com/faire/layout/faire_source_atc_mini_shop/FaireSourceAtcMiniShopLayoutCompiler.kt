package com.faire.layout.faire_source_atc_mini_shop

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.PageTemplate.Companion.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetFaireSourceAtcMiniShopRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

private val APP_SECTION_STYLE = SectionStyle(
    responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
)

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceAtcMiniShopLayoutCompiler @Inject constructor() : LayoutCompiler<GetFaireSourceAtcMiniShopRequest>(
    displayPage = LayoutElement.DisplayPage.FAIRE_SOURCE_ATC_MINI_SHOP,
    displayPageType = DisplayPageType.FAIRE_SOURCE_ATC_MINI_SHOP,
    containerIdentifier = { DisplayPageType.FAIRE_SOURCE_ATC_MINI_SHOP.name },
    regenerateSyncIfEmpty = false,
    badgeRenderingConfig = { _ ->
        LegacyRenderingConfig.FAIRE_SOURCE_ATC_MINI_SHOP
    },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val style = if (context.requestInformation.isMobileApp) APP_SECTION_STYLE else null
        return pageTemplate(FaireSourceAtcMiniShopRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = style,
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
}
