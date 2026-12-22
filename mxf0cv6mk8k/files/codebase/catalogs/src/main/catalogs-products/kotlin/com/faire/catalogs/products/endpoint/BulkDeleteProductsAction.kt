package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.ProductLifecycleStateApiService
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisBulkDeleteProductsBlockingServer
import com.faire.catalogs.proto.MigratingBulkDeleteProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.BulkDeleteProductsRequest
import com.faire.proto.data.BulkDeleteProductsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class BulkDeleteProductsAction @Inject constructor(
    private val productLifecycleStateApiService: ProductLifecycleStateApiService,
) : WebAction, CatalogsRPCServiceMigratingApisBulkDeleteProductsBlockingServer {
    @Post("/api/catalogs/product/bulk-delete/{brandToken}")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.CUSTOMER_SUPPORT, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun bulkDeleteProducts(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @RequestBody request: BulkDeleteProductsRequest,
    ): BulkDeleteProductsResponse {
        return productLifecycleStateApiService.bulkDeleteProducts(brandToken, request)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    override fun BulkDeleteProducts(request: MigratingBulkDeleteProductsRequest): BulkDeleteProductsResponse {
        return bulkDeleteProducts(
            brandToken = request.brandToken!!.toToken(),
            request = request.bulkDeleteProductsRequest!!,
        )
    }
}
