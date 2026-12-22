package com.faire.layout.homepage

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.ResponsiveValue
import com.faire.layout.server_driven_ui_page_composers.HomepageComponentStyler
import com.faire.layout.server_driven_ui_page_composers.HomepageFeedSectionHelper
import com.faire.layout.server_driven_ui_page_composers.HomepageFpsRowsCalculator
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.PageTemplate.Companion.NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.HomepageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.recommendations.HomepageFeedEligibilityChecker
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.S, tabletAndAbove = Spacing.R)

/**
 * Homepage layout compiler that compiles layout elements for the homepage.
 */
@Singleton
class HomepageLayoutCompiler @Inject internal constructor(
    private val settings: Settings,
    private val homepageFeedEligibilityChecker: HomepageFeedEligibilityChecker,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : LayoutCompiler<HomepageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.HOMEPAGE,
    displayPageType = DisplayPageType.HOMEPAGE,
    regenerateSyncIfEmpty = true,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        components.indices.associateWith { i ->
            val filled = components[i].copy(style = ComponentSpacingFiller.fillIfUnset(components[i], DEFAULT_SPACING))
            HomepageComponentStyler.applyContentWidth(listOf(filled), isMobileApp).single().style
        }
    }

    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        val retailer = retailerSessionData?.let { layoutEntitiesProvider.getLayoutRetailer(it.retailerToken) }
        val isEligibleForFeed =
            homepageFeedEligibilityChecker.isRetailerEligibleForDefaultFeed(retailer, isMarketTakeoverActive = false) ||
                homepageFeedEligibilityChecker.isRetailerEligibleForNuxFeed(retailer, isMarketTakeoverActive = false)
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val isImmersiveMobileSpacingEnabled = isMobileApp && retailerSessionData != null &&
            settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        val contentWidth = HomepageFeedSectionHelper.getContentWidth(isMobileApp)
        val topSectionHorizontalPadding = HomepageFeedSectionHelper.getTopSectionResponsiveHorizontalPadding(isMobileApp)

        return pageTemplate(HomepageRecommenderSource) { recs, components ->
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
            if (isEligibleForFeed) {
                val numRowsByViewport =
                    HomepageFpsRowsCalculator.numRowsRequiredForInteractivityByViewportFromComponents(components.allComponents())
                val isFeedRequiredForInteractivity =
                    HomepageFpsRowsCalculator.isFeedRequiredForInteractivity(numRowsByViewport)
                filterablePaginatedSection(
                    isRequiredForInteractivity = isFeedRequiredForInteractivity,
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
                    numRowsRequiredForInteractivityByViewport = numRowsByViewport,
                )
            }
        }
    }
}
