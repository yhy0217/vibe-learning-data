package com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders

import com.faire.browse.algotorial.NavigationTreeNodeAlgotorialTriggerCache
import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECENTLY_VIEWED_RECOMMENDER
import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER
import com.faire.browse.util.BrowseExperienceChecker
import com.faire.category.CategoryPathIdentifiers.VALENTINES_DAY_SHOP
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toSnakeCase
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.GenericServerDrivenLayoutConverter
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SeasonalHubSetting.SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LegacyLayoutElementBuilder
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderDataWithSecondaryIdentifier
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAIN_TEXT_STRING_KEY = "layout.category_page_holiday_shop_c1.jump_back_in_main_text"

/**
 * Emits the browse "Recently viewed" carousel as a native SDUI [Component] instead of going through
 * the [com.faire.proto.data.LayoutElement] `PRODUCT_TILE_CAROUSEL` intermediate.
 *
 * Recently-viewed product tokens are resolved offline in [generate] — once per retailer — and
 * persisted per browse path under this class's own Dynamo column (keyed by
 * [RecommenderDataWithSecondaryIdentifier]), then rendered in [convert]. [update] resolves the
 * per-path algotorial component configuration. [BrowseConfigFetcher] uses this recommender's
 * algotorial component to decide recommendation config and which browse paths surface the carousel.
 * Tiles are built by the shared [RecommenderProductCarouselBuilder].
 *
 * Also serves the LayoutElement-only category-page endpoint
 * (`LayoutBrowseAndCategoryPageAction.categoryPage()`, which browse-hub pages render through):
 * [convert] wraps an equivalent [LayoutElement] instead of building the native SDUI component when
 * [LayoutCompilerContext.convertToLegacyLayoutElementComponents] is set, since that endpoint extracts
 * `Component.layoutElement` and would otherwise silently drop this carousel.
 */
@Singleton
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class BrowseRecentlyViewedSduiRecommenderV2 @Inject internal constructor(
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val genericProductTokenRecommenderFactory: GenericRecommender.Factory<Token<PRODUCT>>,
    private val navigationTreeNodeAlgotorialTriggerCache: NavigationTreeNodeAlgotorialTriggerCache,
    private val browseExperienceChecker: BrowseExperienceChecker,
    private val stringTranslator: StringTranslator,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val genericServerDrivenLayoutConverter: GenericServerDrivenLayoutConverter,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val settings: Settings,
) : IdentifierBasedComponentRecommender<BrowseRecentlyViewedSduiDataV2, BrowseRecentlyViewedSduiDataV2> {

    override val config = RecommenderConfig(
        shuffleTokens = false,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<BrowseRecentlyViewedSduiDataV2>? {
        if (context.retailerToken == null) return null
        val audience = RecommenderRetailer.fromLayoutRetailer(context.retailer)

        // Which browse paths surface the recently-viewed carousel is decided by the algotorial config
        // (keyed by this recommender's own component). BrowseConfigFetcher does that
        // trigger/setting-criteria/registration resolution internally and returns null for paths where
        // the carousel isn't configured, so we simply try every browse path.
        return navigationTreeNodeAlgotorialTriggerCache.getAllNavigationTreeNodeAlgotorialTriggers().keys
            .mapNotNull { pathIdentifier ->
                val productTokens = browseConfigFetcher.getRecommendation(
                    audience = audience,
                    browseIdentifier = pathIdentifier,
                    componentIdentifier = BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER,
                    genericRecommenderFactory = genericProductTokenRecommenderFactory,
                )
                if (productTokens.isNullOrEmpty()) return@mapNotNull null

                BrowseRecentlyViewedSduiDataV2(
                    identifier = identifier,
                    secondaryIdentifier = pathIdentifier,
                    recoveryKeys = productTokens.map { ProductForEnrichment(token = it) },
                )
            }
    }

    override fun update(
        context: LayoutCompilerContext,
        data: BrowseRecentlyViewedSduiDataV2,
    ): BrowseRecentlyViewedSduiDataV2? {
        val pathIdentifier = context.secondaryIdentifier ?: return null
        if (!browseExperienceChecker.isEligible(context.navigationTree, pathIdentifier)) return null
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        if (retailerSessionData != null &&
            (
                pathIdentifier == VALENTINES_DAY_SHOP ||
                    settings.get(retailerSessionData, SEASONAL_HUBS_PRODUCT_SEARCH_RPC_261027)
                )
        ) {
            return null
        }

        val componentConfiguration = browseConfigFetcher.getComponentConfig(
            retailerToken = context.retailerTokenOptional,
            browseIdentifier = pathIdentifier,
            componentIdentifier = BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER,
        ) ?: return null

        val platform = context.platform
        val onClickEventName = componentConfiguration.onClickEventName
            ?: listOf(BROWSE_RECENTLY_VIEWED_RECOMMENDER.toSnakeCase(), pathIdentifier, platform)
                .joinToString("_")
                .lowercase()
        val mainText = componentConfiguration.mainTextTranslationString
            ?.let { stringTranslator.get(it) }
            ?: stringTranslator.get(MAIN_TEXT_STRING_KEY)
        val descriptionText = componentConfiguration.descriptionTextTranslationString
            ?.let { stringTranslator.get(it) }

        return data.copy(
            onClickEventName = onClickEventName,
            mainText = mainText,
            descriptionText = descriptionText,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrowseRecentlyViewedSduiDataV2,
        batch: TileBatch,
    ): List<Component> {
        val componentName = data.onClickEventName!!
        // The plain LayoutElement endpoint (LayoutBrowseAndCategoryPageAction.categoryPage()) extracts
        // Component.layoutElement and drops any Component without one. Serve that endpoint by wrapping
        // the equivalent LayoutElement instead of building the native SDUI component.
        if (context.convertToLegacyLayoutElementComponents) {
            return listOf(
                genericServerDrivenLayoutConverter.createLayoutElementConversionInput(
                    layoutElement = LegacyLayoutElementBuilder.buildProductCarouselElement(
                        context = context,
                        data = data,
                        batch = batch,
                        mainText = data.mainText,
                        placement = BELOW_BREADCRUMB,
                        loggingData = ComponentLoggingData(
                            componentContainerDefinition = ComponentContainerDefinitionConverter
                                .getComponentContainerDefinition(componentName),
                        ),
                        descriptionText = data.descriptionText,
                        categoryPageIdentifier = data.secondaryIdentifier,
                        platform = context.platform,
                        retailerIdentifier = context.retailerTokenOptional?.id,
                    ),
                    requestId = context.requestId,
                ).toLegacyComponent(),
            )
        }
        // Category-page product carousels keep XL (not the builder's XXL default) tablet horizontal
        // margins on web, matching the legacy SDUICarouselComponentConverter category branch. Mobile
        // app keeps the builder's edge-to-edge default.
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val componentContainerStyle = if (isMobileApp) {
            null
        } else {
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    ResponsiveSpacing(tabletAndAbove = Spacing.XL, desktopAndAbove = Spacing.XXL),
                ),
            )
        }
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005,
        )

        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = data.mainText!!,
            subtitle = data.descriptionText,
            componentName = componentName,
            componentContainerData = ComponentContainerDefinitionConverter.getProductComponentContainerData(componentName),
            componentContainerStyle = componentContainerStyle,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }
}

internal data class BrowseRecentlyViewedSduiDataV2(
    override val recommenderClassName: String? = null,
    override val identifier: String?,
    override val secondaryIdentifier: String?,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val onClickEventName: String? = null,
    val mainText: String? = null,
    val descriptionText: String? = null,
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL,
    override val showVerticalImagery: Boolean? = null,
) : RecommenderDataWithProductTiles, RecommenderDataWithSecondaryIdentifier
