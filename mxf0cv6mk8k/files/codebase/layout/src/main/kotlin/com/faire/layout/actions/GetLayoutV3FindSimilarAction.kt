package com.faire.layout.actions

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.GetFindSimilarViewLayoutResponse
import com.faire.proto.data.GetSimilarProductsRequest
import com.faire.proto.data.GetSimilarProductsResponse
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.UserRole
import com.faire.search.find_similar.LayoutSDUIFindSimilarPageFetcher
import com.faire.search.settings.ProductTileGridSettings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SEARCH)
@OpenForTesting
internal class GetLayoutV3FindSimilarAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val layoutSDUIFindSimilarPageFetcher: LayoutSDUIFindSimilarPageFetcher,
    private val productTileGridSettings: ProductTileGridSettings,
) : WebAction {
    @Post("/api/v3/layout/find-similar")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    @LogRequest
    fun apiFetchSDUISimilarProducts(
        @RequestBody request: GetSimilarProductsRequest,
    ): GetSimilarProductsResponse {
        productTileGridSettings.startRecording()
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken
            ?: return GetSimilarProductsResponse()

        val validatedRequest = getValidatedRequest(request)
        return layoutSDUIFindSimilarPageFetcher.getSimilarProducts(
            request = validatedRequest,
            sessionData = sessionData,
            retailerToken = retailerToken,
            pageNumber = request.paginationData!!.pageNumber!!,
        )
    }

    @Get("/api/v3/layout/find-similar/view-layout")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @MonitorLatency
    fun getFindSimilarViewLayout(
        @QueryParam("parentProductToken") parentProductToken: String?,
    ): GetFindSimilarViewLayoutResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.retailerToken == null) {
            return GetFindSimilarViewLayoutResponse()
        }

        val viewLayout = layoutSDUIFindSimilarPageFetcher.getViewLayout(parentProductToken, sessionData)
        return GetFindSimilarViewLayoutResponse(viewLayout = viewLayout)
    }

    private fun getValidatedRequest(request: GetSimilarProductsRequest): GetSimilarProductsRequest {
        requireRequestNotNull(request.paginationData?.pageNumber) { "Missing pageNumber" }
        // Page size is server defined, clients should not set value.
        requireRequest(request.paginationData?.pageSize == null) { "Page size should not be set" }
        val hasProductAnchor = !request.parentProductToken.isNullOrBlank()
        val hasImageAnchor = !request.imageBase64.isNullOrBlank()
        requireRequest(hasProductAnchor != hasImageAnchor) {
            "Exactly one of parent product token or imageBase64 must be provided"
        }
        val imageBase64 = request.imageBase64
        requireRequest(imageBase64 == null || imageBase64.length <= MAX_IMAGE_BASE64_CHARS) {
            "imageBase64 exceeds maximum allowed length ($MAX_IMAGE_BASE64_CHARS characters)"
        }

        val referrer = request.referrerType ?: SearchRequestReferrer.SearchRequestReferrerType.NONE

        return if (hasProductAnchor) {
            requireRequestNotNull(request.parentImpressionId) { "missing parent impression id" }
            // Set rootImpressionId and recursion counter if not set, used for event tracking
            var metadata = request.findSimilarProductsMetadata ?: FindSimilarProductsMetadata()
            if (metadata.rootImpressionId == null) {
                metadata = metadata.copy(rootImpressionId = request.parentImpressionId)
            }
            if (metadata.recursionCounter == null) {
                metadata = metadata.copy(recursionCounter = 0)
            }
            request.copy(referrerType = referrer, findSimilarProductsMetadata = metadata)
        } else {
            // Image anchor — parentImpressionId and FindSimilarProductsMetadata are not applicable
            request.copy(referrerType = referrer)
        }
    }

    companion object {
        // Kept in sync with SearchRecommendedVisualSimilarProductsRpc.MAX_IMAGE_BASE64_CHARS
        internal const val MAX_IMAGE_BASE64_CHARS = 1_000_000
    }
}
