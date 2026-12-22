package com.faire.catalogs.product_templates.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_templates.endpoint.ProductTemplateApiHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.CreateProductTemplateRequest
import com.faire.proto.data.CreateProductTemplateResponse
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
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@OpenForTesting
internal class CreateProductTemplateAction @Inject constructor(
    private val productTemplateApiHelper: ProductTemplateApiHelper,
) : WebAction {
    @Post("/api/catalogs/brand/{brandToken}/product-templates")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @DoNotLogRequest
    fun createProductTemplate(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @RequestBody request: CreateProductTemplateRequest,
    ): CreateProductTemplateResponse {
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        val name = requireRequestNotNull(request.name) { "name" }

        return CreateProductTemplateResponse(
            productTemplate = productTemplateApiHelper.createProductTemplate(
                brandToken = brandToken,
                productToken = productToken,
                name = name,
                includedFields = request.includedFields,
            ),
        )
    }
}
