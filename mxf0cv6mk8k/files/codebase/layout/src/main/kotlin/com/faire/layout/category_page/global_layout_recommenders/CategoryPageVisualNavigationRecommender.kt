package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT_C2_PATHS
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.GiftsHubSetting.GIFTS_HUB_PRODUCT_SEARCH_RPC_261118
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.LayoutPriorities
import com.faire.layout.OnClickEventNames
import com.faire.layout.browse.layout_recommenders.BrowseGlobalLayoutRecommender
import com.faire.layout.category_page.utils.CategoryPageVisualNavigationUtils
import com.faire.layout.category_page.utils.MarketPhaseChecker
import com.faire.layout.category_page.utils.VisualNavigationUpdateXpUtils
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUISingleComponentCustomConvertibleRecommender
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentConversionHelper
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator.Companion.CATEGORY_IMAGE_FAN_TOKEN_PREFIX
import com.faire.promotional_events.PromotionalEventsService
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

private val logger = Logger.getLogger(ProductArea.CATEGORY_RESULTS)

private const val MAX_CATEGORIES_IN_VISUAL_NAV = 20
/** Recommend visual navigation tiles to next-level nodes in category and navigation tree on category pages */
@Singleton
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class CategoryPageVisualNavigationRecommender @Inject internal constructor(
    private val sduiCarouselComponentConversionHelper: SDUICarouselComponentConversionHelper,
    private val categoryPageVisualNavigationUtils: CategoryPageVisualNavigationUtils,
    private val visualNavigationUpdateXpUtils: VisualNavigationUpdateXpUtils,
    private val promotionalEventsService: PromotionalEventsService,
) : BrowseGlobalLayoutRecommender(),
    SDUISingleComponentCustomConvertibleRecommender {

    override val config = RecommenderConfig(
        minTileOverride = 1,
        shuffleTokens = false,
    )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        val pathIdentifiers = categoryPageVisualNavigationUtils.getPathIdsWithVisualNavigationCarousel()

        return pathIdentifiers.map { pathIdentifier ->
            LayoutElement(
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                retailerIdentifier = LayoutElementIdentifier.ALL,
                categoryPageIdentifier = pathIdentifier,
                type = LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
                placement = LayoutElement.Placement.BELOW_TITLE,
                priority = LayoutPriorities.VISUAL_NAV,
                onClickEventName = OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Doesn't hold product or brand tiles
                ),
            )
        }
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val retailer = context.retailer
        val retailerToken = retailer?.token?.toToken<RETAILER>()

        val isMobileApp = context.platform == LayoutElement.Platform.APP

        if (retailerToken == null) {
            logger.warn("retailerToken not available when getting visual nav for: ${layoutElement.categoryPageIdentifier}")
            return null
        }

        // there is a banner on the all brands page on web instead of the visual nav during markets
        if (!isMobileApp &&
            isAllBrandsPage(layoutElement.categoryPageIdentifier) &&
            MarketPhaseChecker.isDuringMarket(promotionalEventsService, retailerToken)
        ) {
            return null
        }

        val categories = categoryPageVisualNavigationUtils.getVisualNavigationTargetPathIds(
            retailerToken = retailerToken.id,
            pathIdentifier = layoutElement.categoryPageIdentifier!!,
            navigationTree = context.navigationTree,
            retailer = retailer,
        )

        val settingsToAssignOnView = settingsToAssignOnView(layoutElement.categoryPageIdentifier)

        if (categories.isEmpty()) {
            if (settingsToAssignOnView.isNotEmpty()) {
                return layoutElement.copy(
                    type = LayoutElement.Type.NO_OP_LAYOUT_ELEMENT,
                    layoutElementDataAssignSettingsOnClientView = settingsToAssignOnView,
                )
            }
            logger.warn("No categories recommended for visual nav for category path: ${layoutElement.categoryPageIdentifier}")
            return null
        }

        return layoutElement.copy(
            layoutElementDataAssignSettingsOnClientView = settingsToAssignOnView,
            type = if (isMobileApp) LayoutElement.Type.MOBILE_VISUAL_NAV_CAROUSEL else layoutElement.type,
            tokens = categories
                .take(MAX_CATEGORIES_IN_VISUAL_NAV)
                .let { visualNavCategory ->
                    if (isMobileApp) {
                        visualNavCategory
                    } else {
                        visualNavCategory.map { "$CATEGORY_IMAGE_FAN_TOKEN_PREFIX$it" }
                    }
                },
        )
    }

    private fun settingsToAssignOnView(categoryPageIdentifier: String?): List<String> {
        if (categoryPageIdentifier != EVERGREEN_GIFT && categoryPageIdentifier !in EVERGREEN_GIFT_C2_PATHS) {
            return listOf()
        }
        return listOf(GIFTS_HUB_PRODUCT_SEARCH_RPC_261118.name)
    }

    private fun isAllBrandsPage(categoryPageIdentifier: String?): Boolean {
        return categoryPageIdentifier?.substringBefore("|") == ALL_BRANDS
    }

    override fun updateOrRemoveBrowseLayout(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        return layoutElement
    }

    override fun getConvertedSDUIComponentClass(layoutElement: LayoutElement): KClass<out Message<*, Nothing>> {
        return visualNavigationUpdateXpUtils.getCustomRecommenderConvertedSDUIComponentClass(layoutElement)
    }

    override fun finalizeSDUIComponent(
        conversionInput: LayoutElementConversionInput,
        baseComponent: Component,
    ): Component {
        val isRevampedMobileVisualNav =
            conversionInput.layoutElement.type == LayoutElement.Type.MOBILE_VISUAL_NAV_CAROUSEL
        return baseComponent.copy(
            style = sduiCarouselComponentConversionHelper.getFinalizedVisualNavCarouselComponentStyle(
                component = baseComponent,
                revampedMobileVisualNavEnabled = isRevampedMobileVisualNav,
            ),
        )
    }
}
