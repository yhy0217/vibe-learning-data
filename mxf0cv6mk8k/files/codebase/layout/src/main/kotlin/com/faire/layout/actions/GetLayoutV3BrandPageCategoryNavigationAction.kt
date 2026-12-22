package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.brand_page.BrandPageNavigationFetcher
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize.CLIENT_SIZE_UNKNOWN
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
@OpenForTesting
internal class GetLayoutV3BrandPageCategoryNavigationAction @Inject constructor(
    private val brandPageNavigationFetcher: BrandPageNavigationFetcher,
) : WebAction {

    @Get("/api/v3/layout/brand-page/category/{brandToken}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    @EndpointPriority(Priority.NORMAL)
    fun getCategoryNavigation(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @QueryParam("clientSize") clientSize: ClientSize?,
        @QueryParam("categoryKey") selectedCategoryKey: String?,
        @QueryParam("query") query: String?,
    ): GetBrandCategoryNavigationResponse {
        if (clientSize == null || clientSize == CLIENT_SIZE_UNKNOWN) {
            throw badRequest("clientSize is required")
        }
        return brandPageNavigationFetcher.getNavigation(brandToken, clientSize, selectedCategoryKey, query)
    }
}
