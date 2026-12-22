package com.faire.layout.homepage

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CoreLayoutSetting.CONDENSED_SHORTCUTS_251027
import com.faire.layout.ResponsiveValue
import com.faire.layout.server_driven_ui_page_composers.HomepageFeedSectionHelper
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.PageTemplate.Companion.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.HomepageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val CONDENSED_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.R)
private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

@Singleton
class MarketsHomepageLayoutCompiler @Inject internal constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : LayoutCompiler<HomepageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
    displayPageType = DisplayPageType.HOMEPAGE,
    regenerateSyncIfEmpty = true,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val isImmersiveMobileSpacingEnabled = isMobileApp && retailerSessionData != null &&
            settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        val contentWidth = HomepageFeedSectionHelper.getContentWidth(isMobileApp)
        val topSectionHorizontalPadding = HomepageFeedSectionHelper.getTopSectionResponsiveHorizontalPadding(isMobileApp)

        return pageTemplate(MarketsHomepageRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(
                    contentWidth = contentWidth,
                    responsiveHorizontalPadding = topSectionHorizontalPadding,
                    responsiveBottomPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                ),
                rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE),
            ) {
                numComponentsRequiredForInteractivity = NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
                componentGroup(recs.header)
            }
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(
                    contentWidth = contentWidth,
                    responsiveHorizontalPadding = topSectionHorizontalPadding,
                ),
                rowSpacing = ResponsiveValue.uniform(Spacing.R),
            ) {
                numComponentsRequiredForInteractivity = NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
                componentGroup(recs.all)
            }
            filterablePaginatedSection(
                isRequiredForInteractivity = false,
                filterBarConfiguration = null,
                interPageSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                style = SectionStyle(
                    contentWidth = contentWidth,
                    responsiveHorizontalPadding = HomepageFeedSectionHelper.getFeedResponsiveHorizontalPadding(
                        isMobileApp = isMobileApp,
                        isImmersiveMobileSpacingEnabled = isImmersiveMobileSpacingEnabled,
                    ),
                    responsiveBottomPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                ),
            )
        }
    }

    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val areCondensedShortcutsEnabled = retailerSessionData != null &&
            settings.get(retailerSessionData, CONDENSED_SHORTCUTS_251027)
        val defaultSpacing = if (areCondensedShortcutsEnabled) CONDENSED_SPACING else DEFAULT_SPACING

        components.indices.associateWith { i ->
            val filled = ComponentSpacingFiller.fillIfUnset(components[i], defaultSpacing)
            if (isMobileApp) filled else filled.copy(contentWidth = ContentWidth.DESKTOP_XLARGE)
        }
    }
}
