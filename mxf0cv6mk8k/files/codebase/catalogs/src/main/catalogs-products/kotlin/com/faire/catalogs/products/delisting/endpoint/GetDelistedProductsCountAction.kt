package com.faire.catalogs.products.delisting.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.BrandProductsDelistedProductsHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetDelistedProductsCountBlockingServer
import com.faire.catalogs.proto.GetDelistedProductsCountRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.product_delisting.DelistedProductsCountResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_DELISTING)
@OpenForTesting
internal class GetDelistedProductsCountAction @Inject constructor(
    private val brandProductsDelistedProductsHelper: BrandProductsDelistedProductsHelper,
) : WebAction,
    CatalogsRPCServiceMigratingApisGetDelistedProductsCountBlockingServer {
    @Get("/api/catalogs/brands/{brand_token}/delisted-products-count")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.GET_BRAND_INFORMATION])
    @EndpointPriority(Priority.NORMAL)
    fun getDelistedProductsCount(
        @PathParam("brand_token") brandTokenString: String,
    ): DelistedProductsCountResponse {
        return GetDelistedProductsCount(
            GetDelistedProductsCountRequest(
                brandToken = brandTokenString,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun GetDelistedProductsCount(request: GetDelistedProductsCountRequest): DelistedProductsCountResponse {
        return brandProductsDelistedProductsHelper.getDelistedProductsCount(request)
    }
}
