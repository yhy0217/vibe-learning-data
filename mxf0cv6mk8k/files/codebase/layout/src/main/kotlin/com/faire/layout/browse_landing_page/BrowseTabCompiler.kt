package com.faire.layout.browse_landing_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.BaseSDUIPageComposer.Companion.DEFAULT_NUM_COMPONENTS_REQUIRED_FOR_INTERACT
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.BrowseLandingPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

/**
 * Compiler for the mobile Browse tab.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class BrowseTabCompiler @Inject internal constructor() : LayoutCompiler<BrowseLandingPageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.BROWSE_TAB,
    displayPageType = DisplayPageType.BROWSE_LANDING_PAGE,
    badgeRenderingConfig = { LegacyRenderingConfig.NO_ELIGIBLE_BADGES },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(BrowseTabRecommenderSource) { recs, _ ->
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
                numComponentsRequiredForInteractivity = DEFAULT_NUM_COMPONENTS_REQUIRED_FOR_INTERACT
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
