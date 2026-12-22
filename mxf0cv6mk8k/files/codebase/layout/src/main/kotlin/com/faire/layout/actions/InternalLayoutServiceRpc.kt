package com.faire.layout.actions

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.FetchBrandTilesRequest
import com.faire.proto.data.FetchBrandTilesResponse
import com.faire.proto.data.FetchLeanProductTilesRequest
import com.faire.proto.data.FetchLeanProductTilesResponse
import com.faire.proto.data.InternalLayoutServiceBlockingServer
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@OpenForTesting
internal class InternalLayoutServiceRpc @Inject constructor(
    private val tileService: TileService,
    private val impressionsRecorder: ImpressionsRecorder,
) : WebAction, InternalLayoutServiceBlockingServer {

    @EndpointPriority(Priority.LOW)
    @UserSession(allowedRoles = [UserRole.ALL])
    @Authenticated(services = ["ai-tools"])
    @LogRequest
    override fun InternalFetchLeanProductTiles(request: FetchLeanProductTilesRequest): FetchLeanProductTilesResponse {
        val requestId = request.requestId ?: ImpressionsRecorder.generateRequestId()

        // Fetch tiles
        val results = tileService.fetchLeanProductTilesWithoutImpressionRecording(
            productTokens = request.productTokens,
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )

        // Record impression request (null request for internal API) and brand impressions
        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = null,
            path = "internal-fetch-lean-product-tiles",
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

        return FetchLeanProductTilesResponse(
            requestId = requestId,
            products = results.productTiles,
            brands = results.brands,
        )
    }

    @EndpointPriority(Priority.LOW)
    @UserSession(allowedRoles = [UserRole.ALL])
    @Authenticated(services = ["ai-tools"])
    @LogRequest
    override fun InternalFetchBrandTiles(request: FetchBrandTilesRequest): FetchBrandTilesResponse {
        val requestId = request.requestId ?: ImpressionsRecorder.generateRequestId()

        // Fetch tiles
        val brandTiles = tileService.fetchBrandTilesWithoutImpressionRecording(
            brandTokens = request.brandTokens.map { it.toToken<BRAND>() },
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )

        // Record impression request and brand impressions
        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = request,
            path = "internal-fetch-brand-tiles",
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

        return FetchBrandTilesResponse(
            requestId = requestId,
            brands = brandTiles,
        )
    }
}
