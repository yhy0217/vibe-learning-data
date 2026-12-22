package com.faire.layout.actions

import com.faire.api.DarkReads
import com.faire.api.common.toValidatedRequiredToken
import com.faire.api.requireRequestNotNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.brand_page.BrandPageGridLayoutFetcher
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsResponse
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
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
@TagProductArea(ProductArea.BRAND_PAGE)
@OpenForTesting
internal class GetLayoutV3BrandPageGridAction @Inject constructor(
    private val brandPageGridLayoutFetcher: BrandPageGridLayoutFetcher,
) : WebAction {
    @Get("/api/v3/layout/brand-page-grid")
    @DarkReads
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    fun brandPageGrid(
        @QueryParam("brandToken") brandToken: Token<BRAND>?,
        @QueryParam("surface") surface: Surface?,
    ): ViewLayout {
        val token = requireRequestNotNull(brandToken) { "brandToken is required" }
        return brandPageGridLayoutFetcher.getViewLayout(brandToken = token, surface = surface)
    }

    @Post("/api/v3/layout/brand-page-filtered-components")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    fun apiFetchBrandPageSDUIFilteredComponents(
        @RequestBody request: GetBrandPageSDUIFilteredComponentsRequest,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedRequiredToken<BRAND>()) { "brandToken is required" }
        requireRequestNotNull(request.paginationData?.pageNumber) { "paginationData.pageNumber is required" }
        return brandPageGridLayoutFetcher.getFilteredComponents(brandToken = brandToken, request = request)
    }

    @Post("/api/v3/layout/brand-page-refinements")
    @DarkReads
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DoNotLogRequest
    fun apiGetBrandPageSDUIRefinements(
        @RequestBody request: GetBrandPageSDUIRefinementsRequest,
    ): GetBrandPageSDUIRefinementsResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedRequiredToken<BRAND>()) { "brandToken is required" }
        return brandPageGridLayoutFetcher.getRefinements(brandToken, request)
    }
}
