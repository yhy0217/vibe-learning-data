package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand_product_tags.endpoint.CreateBrandProductTagApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisCreateProductTagsBlockingServer
import com.faire.catalogs.proto.CreateBrandProductTagsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.CreateBrandProductTagResponse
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
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@OpenForTesting
internal class CreateBrandProductTagAction @Inject constructor(
    private val createBrandProductTagApiHelper: CreateBrandProductTagApiHelper,
) : WebAction, CatalogsRPCServiceMigratingApisCreateProductTagsBlockingServer {
    @Post("/api/catalogs/brand/{brandToken}/product/{productToken}/tag")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @DoNotLogRequest
    fun createBrandProductTag(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @PathParam("productToken") productToken: Token<PRODUCT>,
        @RequestBody createBrandProductTagRequest: CreateBrandProductTagRequest,
    ): CreateBrandProductTagResponse {
        return CreateProductTags(
            CreateBrandProductTagsRequest(
                brandToken = brandToken.id,
                productToken = productToken.id,
                tagNames = createBrandProductTagRequest.tagNames,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @DoNotLogRequest
    override fun CreateProductTags(request: CreateBrandProductTagsRequest): CreateBrandProductTagResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }

        return createBrandProductTagApiHelper.createBrandProductTag(
            brandToken = brandToken,
            productToken = productToken,
            request = CreateBrandProductTagRequest(
                tagNames = request.tagNames,
            ),
        )
    }
}
