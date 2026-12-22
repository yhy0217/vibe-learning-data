package com.faire.catalogs.products.endpoint

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.ProductPreviewService
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.GetProductPreviewResponse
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
@TagProductArea(ProductArea.PRODUCTS_API)
@OpenForTesting
internal class GetProductPreviewAction @Inject constructor(
    private val productPreviewService: ProductPreviewService,
) : WebAction {
    @Docs(
        """
    Returns a product preview (token, name, description, bestImage, maxOptionWholesalePrice) for a given product token.
    Only published products are returned; non-published or not-found products return an empty response.
      """,
    )
    @Get("/api/catalogs/v2/product/{product_token}/preview")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.RETAILER])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun getProductPreview(
        // The token of the product to retrieve. Required
        @PathParam("product_token") productToken: String,
    ): GetProductPreviewResponse {
        return productPreviewService.getPreview(productToken.toToken())
    }
}
