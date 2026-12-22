package com.faire.layout.actions.insights

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.toToken
import com.faire.core.event.EventBusPublishException
import com.faire.core.event.EventPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.product_tiles.presentation.LegacyProductTileConverter
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.Tile
import com.faire.proto.data.UserRole
import com.faire.proto.logging.BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.BrandSurfaceContainer.BRAND_UPDATES_BRANDS
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.BRAND_UPDATES_PRODUCTS
import com.faire.proto.retailer.BrandUpdatesSortBy
import com.faire.proto.retailer.RetailerBrandUpdatesRequest
import com.faire.proto.retailer.RetailerBrandUpdatesResponse
import com.faire.proto.retailer.RetailerInsightViewsRequest
import com.faire.proto.retailer.RetailerInsightViewsResponse
import com.faire.retailers.MarkRetailerInsightsSeenRequestEvent
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

private const val DEFAULT_PAGE_SIZE = 10
private val logger = Logger.getLogger(ProductArea.INSIGHTS_UPDATES_HUB)

@Singleton
@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
@OpenForTesting
internal class LayoutV3InsightsAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val retailerBrandInsightsFetcher: RetailerBrandInsightsFetcher,
    private val impressionsRecorder: ImpressionsRecorder,
    private val eventPublisher: EventPublisher,
    private val clock: Clock,
    private val legacyProductTileConverter: LegacyProductTileConverter,
) : WebAction {
    @Post("/api/v3/layout/insights/updates")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    fun getBrandUpdates(
        @RequestBody request: RetailerBrandUpdatesRequest,
        @QueryParam("sortBy") sortBy: BrandUpdatesSortBy?,
    ): RetailerBrandUpdatesResponse {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: throw badRequest("Retailer is not present")
        val retailerToken = retailerSessionData.retailerToken
        val requestId = ImpressionsRecorder.generateRequestId()
        val (insights, nextPageCursor) = retailerBrandInsightsFetcher.getInsightsByCursor(
            cursor = request.nextPageCursor,
            retailerToken = retailerToken,
            requestId = requestId,
            pageSize = request.pageSize ?: DEFAULT_PAGE_SIZE,
            sortBy = sortBy,
            isFirstPageLoad = request.nextPageCursor == null,
        )
        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = null,
            path = "/api/insights/updates",
            requestId = requestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = BRAND_UPDATES_PRODUCTS,
                    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
                ComponentContainerData.forBrand(
                    brandSurfaceContainer = BRAND_UPDATES_BRANDS,
                    brandContainerVariant = BRAND_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        )
        val brandTokensToImpressionIds = mutableListOf<Pair<Token<BRAND>, String>>()
        val brandUpdateInformationList = insights.map { insight ->
            populateImpressionIds(insight, brandTokensToImpressionIds)
        }
        impressionsRecorder.recordBrandTokenImpressions(
            recordedImpressionRequest = impressionRequest,
            containerName = null,
            brandTokensToImpressionIds = brandTokensToImpressionIds,
            brandSurfaceContainer = BRAND_UPDATES_BRANDS,
            brandContainerVariant = BRAND_CONTAINER_VARIANT_EMPTY,
        )
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = null,
            tiles = brandUpdateInformationList.flatMap { it.productTiles },
            brandsByToken = mapOf(),
            productSurfaceContainer = BRAND_UPDATES_PRODUCTS,
            productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
        return RetailerBrandUpdatesResponse(
            nextPageCursor = nextPageCursor,
            brandUpdateInformationList = renderBrandUpdates(
                retailerSessionData = retailerSessionData,
                insights = brandUpdateInformationList,
            ),
            requestId = requestId,
        )
    }

    @Post("/api/v3/layout/insights/retailer-insight-views")
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @LogRequest
    fun markInsightsAsSeen(
        @RequestBody request: RetailerInsightViewsRequest,
    ): RetailerInsightViewsResponse {
        val sessionData = sessionDataProvider.get() ?: throw badRequest("Missing session data")
        if (sessionData.isImpersonatingOrDelegating) return RetailerInsightViewsResponse()

        val retailerToken = sessionData.retailerToken ?: throw badRequest("Retailer is not present")
        val insightTokens = request.insightTokens.map { it.toToken<RETAILER_BRAND_INSIGHT>() }
        if (insightTokens.isEmpty()) return RetailerInsightViewsResponse()

        try {
            eventPublisher.publish(
                MarkRetailerInsightsSeenRequestEvent(
                    retailerToken = retailerToken,
                    insightTokens = insightTokens,
                    requestedAt = clock.currentDateTime(),
                ),
            )
        } catch (e: EventBusPublishException) {
            logger.error(
                e,
                "Failed to publish MarkRetailerInsightsSeenRequestEvent to event bus",
                mapOf(
                    "stream" to e.getStreamName().toString(),
                    "retailerToken" to retailerToken,
                ),
            )
            throw e
        }

        return RetailerInsightViewsResponse()
    }

    private fun renderBrandUpdates(
        retailerSessionData: RetailerSessionData,
        insights: List<RetailerBrandUpdatesResponse.BrandUpdateInformation>,
    ): List<RetailerBrandUpdatesResponse.BrandUpdateInformation> {
        return insights.map { insight ->
            val renderableTiles = legacyProductTileConverter.convertOrNull(
                tiles = insight.productTiles,
                retailerSessionData = retailerSessionData,
                setting = ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_MY_BRANDS_UPDATES_261118,
                variant = Tile.ProductTileVariant.EVALUATE_TILE,
            ) ?: return insights
            insight.copy(
                productTiles = listOf(),
                renderableProductTiles = renderableTiles,
            )
        }
    }

    private fun populateImpressionIds(
        insight: RetailerBrandUpdatesResponse.BrandUpdateInformation,
        brandTokensToImpressionIds: MutableList<Pair<Token<BRAND>, String>>,
    ): RetailerBrandUpdatesResponse.BrandUpdateInformation {
        val impressionId = insight.impressionId ?: impressionsRecorder.generateImpressionId()
        val brandToken = insight.brandToken?.toToken<BRAND>()
        if (brandToken != null) {
            brandTokensToImpressionIds += brandToken to impressionId
        }
        return insight.copy(impressionId = impressionId)
    }
}
