package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand_product_tags.endpoint.GetBrandProductTagsForProductsApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisGetBrandProductTagsForProductsBlockingServer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.GetBrandProductTagsForProductsRequest
import com.faire.proto.data.GetBrandProductTagsForProductsResponse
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
import com.faire.catalogs.proto.GetBrandProductTagsForProductsRequest as CatalogsGetBrandProductTagsForProductsRequest

@Singleton
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@OpenForTesting
internal class GetBrandProductTagsForProductsAction @Inject constructor(
    private val getBrandProductTagsForProductsApiHelper: GetBrandProductTagsForProductsApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisGetBrandProductTagsForProductsBlockingServer {

    // TODO This should be a `@Get` with `productTokens` as a query param.
    @Post("/api/catalogs/brand/{brandToken}/product/tags/get-tags-for-products")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun getBrandProductTagsForProducts(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @RequestBody getBrandProductTagsForProductsRequest: GetBrandProductTagsForProductsRequest,
    ): GetBrandProductTagsForProductsResponse {
        return getBrandProductTagsForProductsApiHelper.getBrandProductTagsForProducts(
            brandToken = brandToken,
            productTokens = getBrandProductTagsForProductsRequest.productTokens.map { it.toToken() },
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    override fun GetBrandProductTagsForProducts(
        request: CatalogsGetBrandProductTagsForProductsRequest,
    ):
        GetBrandProductTagsForProductsResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }
        return getBrandProductTagsForProductsApiHelper.getBrandProductTagsForProducts(
            brandToken = brandToken,
            productTokens = request.productTokens.map { it.toToken() },
        )
    }
}
