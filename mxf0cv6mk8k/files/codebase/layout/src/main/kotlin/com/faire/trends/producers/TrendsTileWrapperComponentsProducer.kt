package com.faire.trends.producers

import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.OnClickEventNames.TRENDS_DETAILS_PAGE_GRID
import com.faire.layout.generateLayoutID
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.product_tiles.presentation.SduiTileRenderableProductTileAdaptor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.fromLeanProductTileBrandForProductTile
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_TRENDS_261201
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.trends.TrendsComponentsInput
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val TILE_WRAPPER_COMPONENT_TYPE = "TILE_WRAPPER_COMPONENT"

@Singleton
internal class TrendsTileWrapperComponentsProducer @Inject constructor(
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sessionDataProvider: SessionDataProvider,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
) : Producer {
    @Produces
    fun produces(
        input: TrendsComponentsInput,
        leanProductTilesWithBrands: LeanProductTilesWithBrands,
        @RequestId requestId: String,
    ): List<Component> {
        val leanProductTiles = leanProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER_BESTSELLERS_FOCUS].orEmpty()
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val isLoggedOut = input.retailerToken == null
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true
        val renderableTileAdaptor = resolveRenderableTileAdaptor(leanProductTiles)

        return leanProductTiles.mapIndexed { index, leanProductTile ->
            val legacyTile = buildLegacyTile(
                leanProductTile = leanProductTile,
                tilePosition = index,
                brands = leanProductTilesWithBrands.brands,
                urlFactory = urlFactory,
                isLoggedOut = isLoggedOut,
            )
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
                    componentName = TRENDS_DETAILS_PAGE_GRID,
                    requestId = requestId,
                    componentType = TILE_WRAPPER_COMPONENT_TYPE,
                    componentContainerDefinition = ComponentContainerDefinition(
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = ProductSurfaceContainer.TREND_DETAILS_PAGE_GRID,
                            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                ),
                onView = leanProductTile.settingsToAssignOnView
                    .map { Action(assignSetting = AssignSettingAction(settingName = it)) },
                style = Component.ComponentStyle(
                    topSpacing = Spacing.SPACING_NONE,
                    bottomSpacing = Spacing.SPACING_NONE,
                    responsiveTopSpacing = null,
                    responsiveBottomSpacing = null,
                ),
                tileWrapperComponent = TileWrapperComponent(tile = tile),
            )
        }
    }

    private fun buildLegacyTile(
        leanProductTile: LeanProductTile,
        tilePosition: Int,
        brands: Map<String, LeanProductTile.Brand>,
        urlFactory: UrlFactory,
        isLoggedOut: Boolean,
    ): Tile = Tile(
        productTile = Tile.SduiProductTile(
            product = leanProductTile,
            variant = Tile.ProductTileVariant.DISCOVERY_TILE,
            brandInfo = leanProductTile.product?.brandToken?.let { brandToken ->
                BrandTile.fromLeanProductTileBrandForProductTile(brand = brands[brandToken])
            },
        ),
        onClick = listOfNotNull(productPageNavigateAction(leanProductTile, urlFactory, isLoggedOut)),
        loggingData = TileLoggingData(
            instanceIdentifier = leanProductTile.product?.token,
            tilePosition = tilePosition,
        ),
    )

    private fun productPageNavigateAction(
        leanProductTile: LeanProductTile,
        urlFactory: UrlFactory,
        isLoggedOut: Boolean,
    ): Action? {
        val productToken = leanProductTile.product?.token ?: return null
        val baseUrl = urlFactory.productPage(productToken.toToken())
        val finalUrl = if (isLoggedOut) {
            baseUrl.newBuilder()
                .addQueryParameter("product", productToken)
                .apply {
                    leanProductTile.product?.brandToken?.let { brandToken ->
                        addQueryParameter("brand", brandToken)
                    }
                }
                .addQueryParameter("signUp", "product")
                .build()
        } else {
            baseUrl
        }

        return Action(
            navigate = NavigateAction(
                link = sduiNavigationLinkResolver.resolveLink(finalUrl),
            ),
        )
    }

    private fun resolveRenderableTileAdaptor(leanProductTiles: List<LeanProductTile>): RenderableProductTileAdaptor? {
        if (leanProductTiles.isEmpty()) return null
        val sessionData = sessionDataProvider.get() ?: return null
        if (sessionData.isLoggedOut) {
            return renderableTileAdaptorResolver.getLoggedOutRenderableTileAdaptorOrNull(
                sessionData = sessionData,
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_TRENDS_261201,
            )
        }
        return renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005,
        )
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class TrendsTileWrapperComponentsProducerQualifier
