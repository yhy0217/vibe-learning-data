package com.faire.layout.home_feed

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.homepage.HomeFeedProductsService
import com.faire.homepage.HomeFeedProductsService.FeedCachedResultsWithSettings
import com.faire.homepage.critical_restocks.CriticalRestocksFeedExclusions
import com.faire.layout.CoreLayoutSetting.CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout.general_components.SettingToAssignOnView
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_page_composers.FpsProductTileFactory
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithRetrievalAndRankingDebugInfo
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Serves the homepage feed's product grid on the LayoutCompiler path: `produces()` reads one page
 * from the shared [HomeFeedProductsService] session cache and `convert()` ports the legacy
 * tile-wrapper building, one [TileWrapperComponent] per product.
 * [RecommenderConfig.filterContent] is off because the legacy feed serves search's ranked output
 * verbatim (search owns restriction filtering, and dropping items here would desync tile positions
 * from the legacy path); `minTileOverride = 1` keeps short final batches from being dropped by the
 * default minimum.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedGridProducerRecommender @Inject constructor(
    private val homeFeedProductsService: HomeFeedProductsService,
    private val settings: Settings,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val containerStyleApplier: ProductTileContainerStyleApplier,
    private val carouselExperimentFactory: ProductTileImageCarouselExperimentFactory,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
) : ComponentProducerRecommender<HomeFeedGridData>() {

    override val config = RecommenderConfig(
        minTileOverride = 1,
        filterContent = false,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        productsSearch: Result<FeedCachedResultsWithSettings?>,
        criticalRestocksExclusions: Result<CriticalRestocksFeedExclusions>,
    ): RecommenderData? {
        return produced(context) {
            if (context.typedRequest<HomeFeedLayoutRequest>() == null) return@produced null

            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            val requestId = context.requestId ?: return@produced null
            val pageSize = context.pageSize ?: return@produced null
            val pageNumber = context.pageNumber ?: 1

            val productsPage = homeFeedProductsService.getProductsForPage(
                retailerToken = retailerToken,
                userSessionToken = retailerSessionData.userSessionToken.id,
                requestId = requestId,
                pageNumber = pageNumber,
                pageSize = pageSize,
                productsSearch = productsSearch,
                excludedProductTokens = criticalRestocksExclusions.getOrNull()?.productTokens.orEmpty(),
            ) ?: return@produced null

            context.addRetrievalDebugInfoQueries(
                productsPage.retrievalAndRankingDebugInfo?.retrievalDebugInfo?.queries ?: listOf(),
            )

            val recoveryKeys = productsPage.products
            val debugInfoByImpressionId = RecommenderDataWithRetrievalAndRankingDebugInfo.indexByImpressionId(
                recoveryKeys = recoveryKeys,
                retrievalAndRankingDebugInfo = productsPage.retrievalAndRankingDebugInfo,
            )

            HomeFeedGridData(
                recoveryKeys = recoveryKeys,
                retrievalAndRankingDebugInfoByImpressionId = debugInfoByImpressionId,
                settingsToAssignOnView = productsPage.settingsToAssignOnView,
                imageCarouselHintSeenCount = carouselExperimentFactory.getHintSeenCount(
                    retailerToken = retailerToken,
                    isMobileApp = context.platform == Platform.APP,
                ),
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: HomeFeedGridData,
        batch: TileBatch,
    ): List<Component> {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return listOf()
        val pageSize = context.pageSize ?: return listOf()
        val pageNumber = context.pageNumber ?: 1
        val startingPosition = (pageNumber - 1) * pageSize + 1

        val enrichedTiles = data.recoverOrderedProductTiles(context, batch)
        val leanProductTiles = containerStyleApplier.applyForGridSurface(
            enrichedTiles.map { it.productTile.toLeanProductTile() },
        )

        val isMobileApp = context.platform == Platform.APP
        val isGridImmersionEnabled = settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        val isCondensedHomepageTilesEnabled =
            settings.get(retailerSessionData, CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402)
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val productTileVariantFields = HomepageFeedProductTileVariantFields.forRequest(
            isMobileApp = isMobileApp,
            isCondensedHomepageTilesEnabled = isCondensedHomepageTilesEnabled,
        )

        val carouselExperiment = carouselExperimentFactory.create(
            settings = settings,
            retailerSessionData = retailerSessionData,
            leanProductTiles = leanProductTiles,
            isFirstPage = pageNumber == 1,
            hintSeenCount = data.imageCarouselHintSeenCount,
        )

        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
        )

        val componentContainerDefinition = ComponentContainerDefinition(
            productContainerDefinition = ProductContainerDefinition(
                productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )
        val mobileBottomSpacing = when {
            isCondensedHomepageTilesEnabled -> Spacing.S
            isGridImmersionEnabled -> Spacing.XXS
            else -> Spacing.XS
        }

        val components = leanProductTiles.mapIndexedNotNull { index, leanProductTile ->
            val tileWithCarousel = carouselExperiment.applyToTile(
                leanProductTile = leanProductTile,
                tileIndex = index,
            )
            val carouselAssignOnViewActions = carouselExperiment.assignmentOnViewActions(
                tileIndex = index,
                isMobileApp = isMobileApp,
            )

            FpsProductTileFactory.buildComponent(
                leanProductTile = tileWithCarousel,
                tilePosition = startingPosition + index,
                isMobileApp = isMobileApp,
                variant = productTileVariantFields.variant,
                responsiveVariant = productTileVariantFields.responsiveVariant,
                brand = enrichedTiles[index].brand,
                urlFactory = urlFactory,
                navigationResolver = sduiNavigationLinkResolver,
                requestId = context.requestId,
                componentName = OnClickEventNames.HOME_FEED,
                componentContainerDefinition = componentContainerDefinition,
                onView = carouselAssignOnViewActions,
                style = Component.ComponentStyle(
                    topSpacing = Spacing.SPACING_NONE,
                    bottomSpacing = Spacing.SPACING_NONE,
                    responsiveTopSpacing = null,
                    responsiveBottomSpacing = ResponsiveSpacing(
                        mobileAndAbove = mobileBottomSpacing,
                        tabletAndAbove = Spacing.L,
                        desktopAndAbove = Spacing.L,
                    ),
                ),
                renderableTileAdaptor = renderableTileAdaptor,
            )
        }

        return withFirstTileOnView(
            components = withFindSimilarVisualOverwhelmHide(components),
            firstTileOnView = firstTileOnView(pageNumber = pageNumber, isMobileApp = isMobileApp, data = data),
        )
    }

    private fun withFindSimilarVisualOverwhelmHide(components: List<Component>): List<Component> {
        val processedTiles = findSimilarTilePostProcessor.hideForVisualOverwhelmTreatment(
            components.mapNotNull { it.tileWrapperComponent?.tile },
        ).iterator()
        return components.map { component ->
            val tileWrapper = component.tileWrapperComponent
            if (tileWrapper?.tile == null) {
                component
            } else {
                component.copy(tileWrapperComponent = tileWrapper.copy(tile = processedTiles.next()))
            }
        }
    }

    /**
     * Prepends page-level onView actions onto the first component only, so page-scoped experiment
     * assignments fire once per response rather than once per tile.
     */
    private fun withFirstTileOnView(components: List<Component>, firstTileOnView: List<Action>): List<Component> {
        return components.mapIndexed { index, component ->
            if (index == 0) component.copy(onView = firstTileOnView + component.onView) else component
        }
    }

    /**
     * Page-level experiment assignments fire on the very first tile of the feed session (batch 1
     * only): grid-level toggles that have no tile of their own, plus the search-assigned settings
     * riding the response. Per-tile settings stay on their own tiles.
     */
    private fun firstTileOnView(
        pageNumber: Int,
        isMobileApp: Boolean,
        data: HomeFeedGridData,
    ): List<Action> {
        if (pageNumber != 1) return listOf()

        val firstTileAssignOnViewSpecs = buildList {
            add(SettingToAssignOnView(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name))
            if (!isMobileApp) {
                add(
                    SettingToAssignOnView(
                        settingName = CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402.name,
                        viewports = listOf(WebClientSize.MOBILE),
                    ),
                )
            }
        }
        val searchAssignOnViewSpecs = data.settingsToAssignOnView
            .map { SettingToAssignOnView(settingName = it) }

        return firstTileAssignOnViewSpecs.toAssignSettingActions() + searchAssignOnViewSpecs.toAssignSettingActions()
    }
}

/**
 * Per-request grid data: one page of ranked products (recovery keys preserve the search-issued
 * impression ids in [ProductForEnrichment.impressionId]) plus the search-assigned settings and the
 * image-carousel hint seen count that ride along to `convert()`.
 */
internal data class HomeFeedGridData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val retrievalAndRankingDebugInfoByImpressionId: Map<String, RetrievalAndRankingDebugInfoPerProduct> =
        mapOf(),
    val settingsToAssignOnView: List<String>,
    val imageCarouselHintSeenCount: Long,
) : RecommenderDataWithRetrievalAndRankingDebugInfo {
    override val identifier: String? = null
    override val onClickEventName: String? = OnClickEventNames.HOME_FEED
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}
