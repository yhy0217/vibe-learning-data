package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand_product_tags.endpoint.GetAssociatedBrandProductTagsApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetAssociatedProductTagsBlockingServer
import com.faire.catalogs.proto.GetAssociatedBrandProductTagsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.GetAssociatedBrandProductTagsResponse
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
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@OpenForTesting
internal class GetAssociatedBrandProductTagsAction @Inject constructor(
    private val getAssociatedBrandProductTagsApiHelper: GetAssociatedBrandProductTagsApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisGetAssociatedProductTagsBlockingServer {
    @Get("/api/catalogs/brand/{brandToken}/product/{productToken}/tags")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun getAssociatedBrandProductTags(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @PathParam("productToken") productToken: Token<PRODUCT>,
    ): GetAssociatedBrandProductTagsResponse {
        return getAssociatedBrandProductTagsApiHelper.getAssociatedBrandProductTags(
            brandToken = brandToken,
            productToken = productToken,
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    override fun GetAssociatedProductTags(
        request: GetAssociatedBrandProductTagsRequest,
    ): GetAssociatedBrandProductTagsResponse {
        return getAssociatedBrandProductTags(
            brandToken = request.brandToken!!.toToken(),
            productToken = request.productToken!!.toToken(),
        )
    }
}
