package com.faire.layout.logged_out_store_type_page

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.events.ComponentContainerData
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout.products.ProductSearchImpressionUtils
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.proto.data.GetStoreTypePageProductTilesResponse
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.QueryProductsRequestData
import com.faire.search.producers.SearchPageProductTilesProducerGraph
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches product tiles for the logged-out store-type page.
 *
 * Resolves the slug to a Google Store Type, then runs product search (the same
 * [SearchPageProductTilesProducerGraph] pipeline as the discover page product tiles endpoint)
 * with the canonical store type as the search query. Spell-check is disabled because the query is
 * a server-generated canonical string, not user input. Records the impression request and
 * server-side product tile impressions for this surface. Returns an empty response when the slug
 * is unknown.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypeProductTileFetcher @Inject constructor(
    private val googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver,
    private val searchPageProductTilesProducerGraph: SearchPageProductTilesProducerGraph,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val impressionsRecorder: ImpressionsRecorder,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun fetchStoreTypePageProductTiles(
        googleStoreTypeSlug: String,
        pageNumber: Long,
        pageSize: Long,
        containerName: String?,
        sessionData: SessionData,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
    ): GetStoreTypePageProductTilesResponse {
        val storeType = googleStoreTypeSlugResolver.resolveSlug(googleStoreTypeSlug)
            ?: return GetStoreTypePageProductTilesResponse()

        val dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest()
        val requestId = dataFetchIdentifiers.rootDataFetchId
        val searchPageProductTilesData = searchPageProductTilesProducerGraph.produce(
            query = storeType,
            pageNumber = pageNumber,
            pageSize = pageSize,
            filterKeys = listOf(),
            returnRetrievalAndRankingDebugInfo = false,
            doQuerySpellCheck = false,
            requestId = requestId,
            dataFetchIdentifiers = dataFetchIdentifiers,
            referrerType = SearchRequestReferrerType.NONE,
            inputType = null,
            sessionData = sessionData,
            imageId = null,
            requestInformation = actionScopedRequestInformation.getIfInScope(),
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            productContainerDefinition = productSurfaceContainer?.let { surfaceContainer ->
                ProductContainerDefinition(
                    productSurfaceContainer = surfaceContainer,
                    productContainerVariant = productContainerVariant,
                )
            },
        )

        val searchProductsRpcSduiResponse = searchPageProductTilesData.searchProductsRpcSduiResponse
        val products = searchProductsRpcSduiResponse.gridProducts
        val tilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = products.map { ProductForEnrichment.fromProto(it) },
            productsByRenderingConfig = mapOf(
                LegacyRenderingConfig.DISCOVER to products.map { it.token!!.toToken<PRODUCT>() }.distinct(),
            ),
            displayPage = ComponentDisplayPage.LOGGED_OUT_STORE_TYPE_PAGE,
        )
        val productTiles = tilesWithBrands.products[LegacyRenderingConfig.DISCOVER].orEmpty()

        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = QueryProductsRequestData.fromProto(
                proto = searchPageProductTilesData.queryProductsRequest,
                sessionData = sessionData,
            ),
            path = ProductSearchImpressionUtils.getEventPath(storeType),
            requestId = requestId,
            cachedRequestId = searchProductsRpcSduiResponse.cachedRequestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = productSurfaceContainer,
                    productContainerVariant = productContainerVariant,
                ),
            ),
            rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
            serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
        )
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = recordedImpressionRequest,
            containerName = containerName,
            tiles = productTiles,
            brandsByToken = tilesWithBrands.brands,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )

        return GetStoreTypePageProductTilesResponse(
            productTiles = productTiles,
            brandsByToken = tilesWithBrands.brands,
            paginationData = searchProductsRpcSduiResponse.paginationData,
            requestId = requestId,
        )
    }
}
