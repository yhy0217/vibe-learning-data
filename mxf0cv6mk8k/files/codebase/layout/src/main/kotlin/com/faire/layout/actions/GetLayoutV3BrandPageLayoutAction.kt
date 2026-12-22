package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.DarkReads
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.events.ImpressionsRecorder
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.brand_page.BrandPageLayoutFetcher
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutResponse
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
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
@TagProductArea(ProductArea.BRAND_PAGE)
@OpenForTesting
internal class GetLayoutV3BrandPageLayoutAction @Inject constructor(
    private val brandPageLayoutFetcher: BrandPageLayoutFetcher,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : WebAction {
    @Post("/api/v3/layout/brand-page")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @EnableInputValidation
    @LogRequest
    fun apiBrandPageLayout(
        @RequestBody request: BrandPageLayoutRequest,
    ): BrandPageLayoutResponse {
        val brandToken = validateBrandPageRequest(request.brandToken, request.minimumSimilarBrands)
        val requestId = ImpressionsRecorder.generateRequestId()

        val layoutElements = brandPageLayoutFetcher.getElements(
            // Default to ALL_CAROUSELS to continue supporting the legacy behaviour.
            // Will be cleaned up with https://fairewholesale.atlassian.net/browse/FD-306036
            request = request.copy(carouselsToReturn = request.carouselsToReturn ?: BrandPageLayoutRequest.CarouselsToReturn.ALL_CAROUSELS),
            requestId = requestId,
            brandToken = brandToken,
        )

        return BrandPageLayoutResponse(
            layoutElements = layoutElements,
            requestId = requestId,
        )
    }

    @Get("/api/v3/layout/brand-page")
    @DarkReads
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    fun apiBrandPageSDUI(
        @QueryParam("brandToken") brandTokenString: String?,
        @QueryParam("minimumSimilarBrands") minimumSimilarBrands: Int?,
        @QueryParam("carouselsToReturn") carouselsToReturn: BrandPageLayoutRequest.CarouselsToReturn?,
    ): ViewLayout {
        val brandToken = validateBrandPageRequest(brandTokenString, minimumSimilarBrands)

        val request = BrandPageLayoutRequest(
            brandToken = brandTokenString,
            minimumSimilarBrands = minimumSimilarBrands,
            // This may look a bit odd, but by default we assume clients want only the bottom carousels,
            // since originally that's what this API was used for.
            // Clients can ask for NOT_BOTTOM_CAROUSELS explicitly if they want those.
            // Requesting ALL_CAROUSELS is deprecated.
            // The entire notion of CarouselsToReturn will be removed once we move to full-page SDUI for the brand page.
            carouselsToReturn = carouselsToReturn ?: BrandPageLayoutRequest.CarouselsToReturn.BOTTOM_CAROUSELS,
        )

        return brandPageLayoutFetcher.getSDUIPage(
            request = request,
            brandToken = brandToken,
        )
    }

    private fun validateBrandPageRequest(requestedBrandToken: String?, minimumSimilarBrands: Int?): Token<BRAND> {
        requireRequest(minimumSimilarBrands == null || minimumSimilarBrands >= 0) {
            "minimumSimilarBrands need to be non-negative or not specified"
        }

        val brandTokenString = requireRequestNotNull(requestedBrandToken) { "brandToken is required" }
        requireRequest(brandTokenString.isValidTokenOf(BRAND)) { "Invalid brandToken format" }
        val brandToken = brandTokenString.toToken<BRAND>()

        val brand = layoutEntitiesProvider.getLayoutBrand(brandToken)
        if (brand.active != true) throw notFound(brandToken)

        return brandToken
    }
}
