package com.faire.catalogs.product_templates.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_templates.endpoint.ProductTemplateApiHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.ListProductTemplatesResponse
import com.faire.proto.data.UserRole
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
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@OpenForTesting
internal class ListProductTemplatesAction @Inject constructor(
    private val productTemplateApiHelper: ProductTemplateApiHelper,
) : WebAction {
    @Get("/api/catalogs/brand/{brandToken}/product-templates")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun listProductTemplates(
        @PathParam("brandToken") brandToken: Token<BRAND>,
    ): ListProductTemplatesResponse {
        return ListProductTemplatesResponse(
            productTemplates = productTemplateApiHelper.listProductTemplates(brandToken),
        )
    }
}
