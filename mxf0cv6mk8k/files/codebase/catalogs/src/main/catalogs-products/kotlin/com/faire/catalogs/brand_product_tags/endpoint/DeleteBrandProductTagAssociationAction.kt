package com.faire.catalogs.brand_product_tags.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.brand_product_tags.endpoint.DeleteBrandProductTagApiHelper
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisDeleteProductTagAssociationBlockingServer
import com.faire.catalogs.proto.DeleteBrandProductTagAssociationRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.DeleteBrandProductTagAssociationResponse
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
@TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)
@OpenForTesting
internal class DeleteBrandProductTagAssociationAction @Inject constructor(
    private val deleteBrandProductTagApiHelper: DeleteBrandProductTagApiHelper,
) : WebAction,
    CatalogsRPCServiceMigratingApisDeleteProductTagAssociationBlockingServer {
    @Delete("/api/catalogs/brand/{brandToken}/product/{productToken}/tags/{token}")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun deleteBrandProductTagAssociation(
        @PathParam("brandToken") brandToken: Token<BRAND>,
        @PathParam("productToken") productToken: Token<PRODUCT>,
        @PathParam("token") brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
    ): DeleteBrandProductTagAssociationResponse {
        return DeleteProductTagAssociation(
            request = DeleteBrandProductTagAssociationRequest(
                brandToken = brandToken.id,
                productToken = productToken.id,
                brandProductTagToken = brandProductTagToken.id,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    override fun DeleteProductTagAssociation(
        request: DeleteBrandProductTagAssociationRequest,
    ): DeleteBrandProductTagAssociationResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }

        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }

        val brandProductTagToken = requireRequestNotNull(
            request.brandProductTagToken?.toValidatedToken<BRAND_PRODUCT_TAG>(),
        ) { "brandProductTagToken" }

        return deleteBrandProductTagApiHelper.deleteBrandProductTag(
            brandToken = brandToken,
            productToken = productToken,
            brandProductTagToken = brandProductTagToken,
        )
    }
}
