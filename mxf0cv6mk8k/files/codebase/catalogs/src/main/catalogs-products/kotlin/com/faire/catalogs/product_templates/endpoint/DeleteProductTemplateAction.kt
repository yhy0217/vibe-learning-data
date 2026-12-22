package com.faire.catalogs.product_templates.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_templates.endpoint.ProductTemplateApiHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.DeleteProductTemplateResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@OpenForTesting
internal class DeleteProductTemplateAction @Inject constructor(
    private val productTemplateApiHelper: ProductTemplateApiHelper,
) : WebAction {
    @Delete("/api/catalogs/brand/{brandToken}/product-templates/{token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun deleteProductTemplate(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @PathParam("token") token: Token<PRODUCT_TEMPLATE>,
    ): DeleteProductTemplateResponse {
        productTemplateApiHelper.deleteProductTemplate(brandToken = brandToken, token = token)

        return DeleteProductTemplateResponse()
    }
}
