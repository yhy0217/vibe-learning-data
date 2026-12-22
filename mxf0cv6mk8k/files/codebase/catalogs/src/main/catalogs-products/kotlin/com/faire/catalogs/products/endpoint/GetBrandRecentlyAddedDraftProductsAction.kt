package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.endpoint.RecentlyAddedDraftProductsApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetBrandRecentlyAddedDraftProductsBlockingServer
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsRequest
import com.faire.proto.product.GetBrandRecentlyAddedDraftProductsResponse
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
internal class GetBrandRecentlyAddedDraftProductsAction @Inject constructor(
    private val recentlyAddedDraftProductsApiHelper: RecentlyAddedDraftProductsApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisGetBrandRecentlyAddedDraftProductsBlockingServer {
    // TODO this should be a `@Get` with query params
    @Post("/api/catalogs/brand/products/recently-added-draft-products")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun getBrandRecentlyAddedDraftProducts(
        @RequestBody request: GetBrandRecentlyAddedDraftProductsRequest,
    ): GetBrandRecentlyAddedDraftProductsResponse = GetBrandRecentlyAddedDraftProducts(request)

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    override fun GetBrandRecentlyAddedDraftProducts(
        request: GetBrandRecentlyAddedDraftProductsRequest,
    ): GetBrandRecentlyAddedDraftProductsResponse {
        return recentlyAddedDraftProductsApiHelper.getProducts(request)
    }
}
