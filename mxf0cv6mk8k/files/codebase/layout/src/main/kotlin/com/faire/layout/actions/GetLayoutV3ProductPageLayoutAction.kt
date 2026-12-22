package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.DarkReads
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.events.ImpressionsRecorder
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.product_page.BrandPageSearchContextFactory
import com.faire.layout.product_page.ProductPageLayoutFetcher
import com.faire.layout.product_page.ProductPageSduiPageFetcher
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
@OpenForTesting
internal class GetLayoutV3ProductPageLayoutAction @Inject constructor(
    private val consolidatedProductPageLayoutFetcher: ProductPageLayoutFetcher,
    private val productPageSduiPageFetcher: ProductPageSduiPageFetcher,
    private val transactor: Transactor,
) : WebAction {
    @Post("/api/v3/layout/product-page")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.CRITICAL)
    @MonitorLatency
    @LogRequest
    fun apiProductPageLayout(
        @RequestBody request: ProductPageLayoutRequest,
    ): ProductPageLayoutResponse {
        val requestId = ImpressionsRecorder.generateRequestId()
        return ProductPageLayoutResponse(
            layoutElements = consolidatedProductPageLayoutFetcher.getLayoutElements(request, requestId),
            requestId = requestId,
        )
    }

    @Get("/api/v3/layout/product-page")
    @DarkReads
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.CRITICAL)
    @MonitorLatency
    fun apiProductPageSDUI(
        @QueryParam("productToken") productToken: String?,
        @QueryParam("gridSize") gridSize: ProductPageLayoutRequest.GridSize?,
        @QueryParam("layoutElementsDataLimit") layoutElementsDataLimit: Int?,
        @Suppress("unused") @QueryParam("version") sduiVersion: Int?,
        @QueryParam("referringProductBasedCollectionToken") referringProductBasedCollectionToken:
        Token<PRODUCT_BASED_COLLECTION>?,
        @QueryParam("parentImpressionId") parentImpressionId: String?,
        @QueryParam("bQ") brandSearchQuery: String?,
        @QueryParam("bF") brandSearchFilters: List<String>?,
        @QueryParam("bS") brandSearchOrigin: String?,
    ): ViewLayout {
        if (productToken == null) throw notFound(message = "Must pass in product token")

        val normalizedRequest = ProductPageLayoutRequest(
            productToken = productToken,
            gridSize = gridSize,
            isSDUI = true,
            referringProductBasedCollectionToken = referringProductBasedCollectionToken?.id,
            layoutElementsDataLimit = layoutElementsDataLimit,
            parentImpressionId = parentImpressionId,
            brandPageSearchContext = BrandPageSearchContextFactory.fromBrandSearchParams(
                brandSearchQuery = brandSearchQuery,
                brandSearchFilters = brandSearchFilters,
                brandSearchOrigin = brandSearchOrigin,
            ),
        )

        return productPageSduiPageFetcher.getSDUIPage(normalizedRequest)
    }

    @Get("/api/v3/layout/{product_token}/more-from-brand")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(priority = Priority.NORMAL)
    @TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
    @DarkReads
    fun apiProductPageMoreFromBrand(
        @PathParam("product_token") productToken: Token<PRODUCT>?,
        @QueryParam("max_results") maxResults: Int?,
        @QueryParam("referring_product_based_collection_token") productCollectionToken:
        Token<PRODUCT_BASED_COLLECTION>?,
    ): ProductPageMoreFromBrandWithLeanResponse {
        if (productToken == null) {
            throw badRequest("Must pass in product token")
        }

        if ((maxResults ?: 0) > 50) {
            throw badRequest("Max results too high")
        }
        transactor.callReplicaReadOnly { session ->
            if (!ProductsQueries.existsWithToken(session, productToken)) {
                throw notFound(productToken, "No Product found with token of $productToken")
            }
        }

        val normalizedRequest = ProductPageLayoutRequest(
            productToken = productToken.id,
            maxResultsForGrid = maxResults,
            referringProductBasedCollectionToken = productCollectionToken?.id,
        )

        return consolidatedProductPageLayoutFetcher.getLegacyMiniShopResponse(normalizedRequest)
    }
}
