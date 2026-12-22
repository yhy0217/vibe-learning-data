package com.faire.layout.category_page.grid

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.CatNavLayoutSetting.CATNAV_INFINITE_SCROLL_WEB_261014
import com.faire.layout.CatNavLayoutSetting.CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.SduiTileRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.server_driven_ui_page_composers.CategoryPageTileLoggingEvents
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentFactory
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.Tile
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val INFINITE_SCROLL_ASSIGNMENT_TILE_NUMBER = 12L

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageProductTileComponentsBuilder @Inject constructor(
    private val settings: Settings,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val containerStyleApplier: ProductTileContainerStyleApplier,
    private val carouselExperimentFactory: ProductTileImageCarouselExperimentFactory,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
    private val impressionPathResolver: CategoryPageGridImpressionPathResolver,
) {
    fun build(
        enrichedTiles: List<EnrichedProductTile>,
        data: CategoryPageProductGridData,
        retailerSessionData: RetailerSessionData,
        isMobileApp: Boolean,
    ): List<Component> {
        val tilesWithProducts = enrichedTiles.zip(toLeanProductTiles(enrichedTiles, isMobileApp))
            .mapNotNull { (enrichedTile, leanProductTile) ->
                val productToken = leanProductTile.product?.token ?: return@mapNotNull null
                TileWithProduct(enrichedTile, leanProductTile, productToken)
            }
        val leanProductTiles = tilesWithProducts.map { it.leanProductTile }
        val carouselExperiment = carouselExperimentFactory.create(
            settings = settings,
            retailerSessionData = retailerSessionData,
            leanProductTiles = leanProductTiles,
            isFirstPage = data.searchInput.pageNumber == 1L,
            hintSeenCount = data.imageCarouselHintSeenCount,
        )
        val hasCarouselTile = carouselExperiment.firstCarouselTileIndex >= 0
        val variant = if (isMobileApp && settings.get(retailerSessionData, CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109)) {
            Tile.ProductTileVariant.CONDENSED
        } else {
            Tile.ProductTileVariant.DISCOVERY_TILE
        }
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val impressionPath = impressionPathResolver.resolve(
            categoryPathIdentifier = data.searchInput.categoryPathIdentifier,
            isBrandBased = data.searchInput.isBrandBased,
        )
        val gridViewSettingNames = CategoryPageGridTileWrapperFactory.gridViewSettingNames(
            searchSettingNames = data.settingsToAssignOnGridView,
            assignCondensedMobileTiles = isMobileApp,
            assignCatNavRedesign = data.isCatNavRedesignEligible,
        )

        val (productTokens, tiles) = tilesWithProducts.mapIndexedNotNull { index, (enrichedTile, leanProductTile, productToken) ->
            SDUIProductTileFactory.buildTile(
                leanProductTile = if (hasCarouselTile) {
                    carouselExperiment.applyToTile(leanProductTile = leanProductTile, tileIndex = index)
                } else {
                    leanProductTile
                },
                tilePosition = index + 1,
                isMobileApp = isMobileApp,
                variant = variant,
                brandSource = enrichedTile.brand?.let { SDUIProductTileFactory.TileBrandSource.SingleBrand(it) },
                urlFactory = urlFactory,
                navigationResolver = sduiNavigationLinkResolver,
                // The legacy tile is converted below, after find similar post-processing.
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
            )?.let { tile -> productToken to tile }
        }.unzip()
        val processedTiles = findSimilarTilePostProcessor.hideForVisualOverwhelmTreatment(tiles)
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = retailerSessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005,
        )

        return processedTiles.mapIndexed { index, tile ->
            CategoryPageGridTileWrapperFactory.buildComponent(
                tile = renderableTileAdaptor?.let { adaptor ->
                    SduiTileRenderableProductTileAdaptor.adapt(
                        tile = tile,
                        renderableTileAdaptor = adaptor,
                        isMobileApp = isMobileApp,
                    )
                } ?: tile,
                instanceToken = productTokens[index],
                tileIndex = index,
                componentName = ProductTileScreenContainer.CATEGORY_PRODUCT_RESULTS_PRODUCTS.name,
                batchViewEventName = CategoryPageTileLoggingEvents.PRODUCTS_BATCH_VIEW,
                requestId = data.requestId,
                gridViewSettingNames = gridViewSettingNames,
                impressionPath = impressionPath,
                tileOnView = carouselExperiment.assignmentOnViewActions(tileIndex = index, isMobileApp = isMobileApp) +
                    infiniteScrollAssignment(data, tileIndex = index),
            )
        }
    }

    private fun infiniteScrollAssignment(data: CategoryPageProductGridData, tileIndex: Int): List<Action> {
        val tileNumber = (data.searchInput.pageNumber - 1) * data.pageSize + tileIndex + 1
        if (!data.isInfiniteScrollEligible || tileNumber != INFINITE_SCROLL_ASSIGNMENT_TILE_NUMBER) return listOf()

        return setOf(CATNAV_INFINITE_SCROLL_WEB_261014.name).toAssignSettingActions()
    }

    private fun toLeanProductTiles(enrichedTiles: List<EnrichedProductTile>, isMobileApp: Boolean): List<LeanProductTile> {
        val appContainerStyle = containerStyleApplier.gridContainerStyle().takeIf { isMobileApp }
        return enrichedTiles.map { enrichedTile ->
            val leanProductTile = enrichedTile.productTile.toLeanProductTile()
            leanProductTile.copy(
                badgeList = leanProductTile.badgeList ?: BadgeList(badges = listOf()),
                containerStyle = appContainerStyle ?: leanProductTile.containerStyle,
            )
        }
    }
}

private data class TileWithProduct(
    val enrichedTile: EnrichedProductTile,
    val leanProductTile: LeanProductTile,
    val productToken: String,
)
