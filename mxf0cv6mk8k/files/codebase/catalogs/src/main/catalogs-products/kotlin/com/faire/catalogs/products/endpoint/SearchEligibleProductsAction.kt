package com.faire.catalogs.products.endpoint

import com.faire.catalogs.products.endpoint.SearchEligibleProductsApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisSearchEligibleProductsBlockingServer
import com.faire.catalogs.proto.CatalogsRPCServiceSearchEligibleProductsExternalBlockingServer
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@OpenForTesting
internal class SearchEligibleProductsAction @Inject internal constructor(
    private val searchEligibleProductsApiHelper: SearchEligibleProductsApiHelper,
) : WebAction,
    CatalogsRPCServiceMigratingApisSearchEligibleProductsBlockingServer,
    CatalogsRPCServiceSearchEligibleProductsExternalBlockingServer {
    // TODO This should be `@Get` with query parameters
    @Post("/api/catalogs/brand/products/search-eligible")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun searchEligibleProducts(
        @RequestBody request: SearchEligibleProductsRequest,
    ): SearchEligibleProductsResponse = SearchEligibleProducts(request)

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    override fun SearchEligibleProducts(request: SearchEligibleProductsRequest): SearchEligibleProductsResponse {
        return searchEligibleProductsApiHelper.searchEligibleProducts(request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    override fun SearchEligibleProductsExternal(
        request: SearchEligibleProductsRequest,
    ): SearchEligibleProductsResponse = SearchEligibleProducts(request)
}
