package com.faire.reorder_hub.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.OnClickEventNames.REORDER_HUB_PRODUCT_GRID
import com.faire.layout.generateLayoutID
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.SduiTileRenderableProductTileAdaptor
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory.TileBrandSource
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LeanProductTile.ContainerStyle.DEFAULT
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MOBILE_ROW = 2
private const val DESKTOP_ROW = 5

@Singleton
internal class ReorderHubProductTileComponentsProducer @Inject constructor(
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
    private val productTileContainerStyleApplier: ProductTileContainerStyleApplier,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : Producer {
    @Produces
    fun produce(
        @RequestId requestId: String,
        leanProductTilesWithBrands: LeanProductTilesWithBrands,
        sessionData: SessionData,
    ): List<Component> {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true
        val interactivityThreshold = if (isMobileApp) MOBILE_ROW else DESKTOP_ROW
        val containerStyle = if (isMobileApp) productTileContainerStyleApplier.gridContainerStyle() else DEFAULT

        val brandSource = TileBrandSource.MultipleBrands(
            leanProductTilesWithBrands.brands.mapKeys { it.key.toToken<BRAND>() },
        )

        val leanProductTiles = leanProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER_PREVIOUS_ORDERED_FOCUS]
            .orEmpty()

        var renderedIndex = 0
        val builtTiles = leanProductTiles.mapNotNull { leanProductTile ->
            val tilePosition = renderedIndex
            val tile = SDUIProductTileFactory.buildTile(
                leanProductTile = leanProductTile.copy(containerStyle = containerStyle),
                tilePosition = tilePosition,
                isMobileApp = isMobileApp,
                variant = Tile.ProductTileVariant.DISCOVERY_TILE,
                brandSource = brandSource,
                urlFactory = urlFactory,
                navigationResolver = sduiNavigationLinkResolver,
                // The legacy tile is converted below, after find similar post-processing.
                tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
            ) ?: return@mapNotNull null
            renderedIndex++
            tilePosition to tile
        }

        val tilesWithEducation = findSimilarTilePostProcessor.applyToSduiTiles(
            tiles = builtTiles.map { it.second },
            isFirstPage = true,
            isMobileApp = isMobileApp,
        )

        val renderableTileAdaptor = resolveRenderableTileAdaptor(sessionData, tilesWithEducation)

        return builtTiles.mapIndexed { index, (tilePosition, _) ->
            val legacyTile = tilesWithEducation[index]
            val tile = if (renderableTileAdaptor != null) {
                SduiTileRenderableProductTileAdaptor.adapt(
                    tile = legacyTile,
                    renderableTileAdaptor = renderableTileAdaptor,
                    isMobileApp = isMobileApp,
                )
            } else {
                legacyTile
            }
            Component(
                id = generateLayoutID(),
                loggingData = ComponentLoggingData(
                    componentName = REORDER_HUB_PRODUCT_GRID,
                    componentType = "TILE_WRAPPER_COMPONENT",
                    requestId = requestId,
                    componentContainerDefinition = ComponentContainerDefinition(
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID,
                            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                ),
                style = Component.ComponentStyle(
                    topSpacing = Spacing.SPACING_NONE,
                    bottomSpacing = Spacing.SPACING_NONE,
                    responsiveTopSpacing = null,
                    responsiveBottomSpacing = null,
                ),
                isRequiredForInteractivity = tilePosition < interactivityThreshold,
                tileWrapperComponent = TileWrapperComponent(tile = tile),
            )
        }
    }

    private fun resolveRenderableTileAdaptor(
        sessionData: SessionData,
        tiles: List<Tile>,
    ): RenderableProductTileAdaptor? {
        if (tiles.isEmpty()) return null
        return renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
        )
    }
}
