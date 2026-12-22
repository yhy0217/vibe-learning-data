package com.faire.layout.actions

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.product_tiles.presentation.LegacyProductTileConverter
import com.faire.layout.server_driven_ui_converters.utils.fromLeanProductTileBrandForProductTile
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_BULK_PRODUCT_TILES_261204
import com.faire.proto.data.BrandTile
import com.faire.proto.data.GetBulkBrandTilesRequest
import com.faire.proto.data.GetBulkBrandTilesResponse
import com.faire.proto.data.GetBulkProductTilesRequest
import com.faire.proto.data.GetBulkProductTilesResponse
import com.faire.proto.data.Tile
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
@OpenForTesting
internal class GetLayoutV3TilesAction @Inject constructor(
    private val tileService: TileService,
    private val impressionsRecorder: ImpressionsRecorder,
    private val legacyProductTileConverter: LegacyProductTileConverter,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {
    @Post("/api/v3/layout/bulk-product-tiles")
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.LOW)
    @MonitorLatency
    @LogRequest
    fun getLayoutV3BulkProductTiles(
        @RequestBody request: GetBulkProductTilesRequest,
    ): GetBulkProductTilesResponse {
        val requestId = ImpressionsRecorder.generateRequestId()

        // Fetch tiles
        val results = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = request.productTokens,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            filterRestrictedProducts = true,
        )

        // Record impression request and product impressions
        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = request,
            path = "layout-fetch-bulk-product-tiles",
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = request.productContainerDefinition?.productSurfaceContainer,
                    productContainerVariant = request.productContainerDefinition?.productContainerVariant,
                ),
            ),
        )

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = recordedImpressionRequest,
            containerName = null,
            tiles = results.productTiles,
            brandsByToken = results.brands,
            productSurfaceContainer = request.productContainerDefinition?.productSurfaceContainer,
            productContainerVariant = request.productContainerDefinition?.productContainerVariant,
        )

        val renderableProductTiles = legacyProductTileConverter.convertForSessionOrNull(
            tiles = results.productTiles,
            sessionData = sessionDataProvider.get(),
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_BULK_PRODUCT_TILES_261204,
            variant = request.renderableProductTileVariant ?: Tile.ProductTileVariant.DISCOVERY_TILE,
            brand = { tile ->
                BrandTile.fromLeanProductTileBrandForProductTile(brand = results.brands[tile.product?.brandToken])
            },
        )

        return GetBulkProductTilesResponse(
            requestId = requestId,
            productTiles = if (renderableProductTiles.isNullOrEmpty()) results.productTiles else listOf(),
            brandsByToken = results.brands,
            renderableProductTiles = renderableProductTiles.orEmpty(),
        )
    }

    @Post("/api/v3/layout/bulk-brand-tiles")
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.LOW)
    @MonitorLatency
    @LogRequest
    fun getLayoutV3BulkBrandTiles(
        @RequestBody request: GetBulkBrandTilesRequest,
    ): GetBulkBrandTilesResponse {
        val requestId = ImpressionsRecorder.generateRequestId()

        // Fetch tiles
        val brandTiles = tileService.fetchBrandTilesWithoutImpressionRecording(
            brandTokens = request.brandTokens.map { it.toToken<BRAND>() },
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )

        // Record impression request and brand impressions
        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = request,
            path = "layout-fetch-bulk-brand-tiles",
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forBrand(
                    brandSurfaceContainer = request.brandContainerDefinition?.brandSurfaceContainer,
                    brandContainerVariant = request.brandContainerDefinition?.brandContainerVariant,
                ),
            ),
        )

        impressionsRecorder.recordBrandTiles(
            recordedImpressionRequest = recordedImpressionRequest,
            containerName = null,
            brandTiles = brandTiles,
            brandSurfaceContainer = request.brandContainerDefinition?.brandSurfaceContainer,
            brandContainerVariant = request.brandContainerDefinition?.brandContainerVariant,
        )

        return GetBulkBrandTilesResponse(
            requestId = requestId,
            brandTiles = brandTiles,
        )
    }
}
