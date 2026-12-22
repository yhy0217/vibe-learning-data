package com.faire.catalogs.products.admin.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.admin.service.AdminProductInventoryInsightsReadService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.admin.AdminProductInventoryInsightsResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.INVENTORY)
@OpenForTesting
internal class AdminProductInventoryInsightsAction @Inject constructor(
    private val adminProductInventoryInsightsReadService: AdminProductInventoryInsightsReadService,
) : WebAction {

    @Get("/api/catalogs/admin/product/{product_token}/inventory-insights")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun getProductInventoryInsights(
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): AdminProductInventoryInsightsResponse {
        return adminProductInventoryInsightsReadService.fetch(productToken)
    }
}
