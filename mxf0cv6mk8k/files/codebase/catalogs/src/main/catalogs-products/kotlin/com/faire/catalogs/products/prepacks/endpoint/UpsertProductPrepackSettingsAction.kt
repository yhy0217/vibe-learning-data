package com.faire.catalogs.products.prepacks.endpoint

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.ProductPrepackSettingsService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UpsertProductPrepackSettingsRequest
import com.faire.proto.data.UpsertProductPrepackSettingsResponse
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
@TagProductArea(ProductArea.PREPACKS)
@OpenForTesting
internal class UpsertProductPrepackSettingsAction @Inject constructor(
    private val productPrepackSettingsService: ProductPrepackSettingsService,
) : WebAction {

    @Docs("Upserts the prepack settings for a product.")
    @Post("/api/catalogs/brand/{brand_token}/products/{product_token}/prepack-settings")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.NORMAL)
    @LogRequest
    fun upsertProductPrepackSettings(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("product_token") productToken: Token<PRODUCT>,
        @RequestBody request: UpsertProductPrepackSettingsRequest,
    ): UpsertProductPrepackSettingsResponse {
        requireNotNull(request.enableOpenSizingForUnpublishedPrePacks) {
            "enableOpenSizingForUnpublishedPrePacks is required"
        }

        val productPrepackSettings = productPrepackSettingsService.upsertSettings(
            brandToken = brandToken,
            productToken = productToken,
            request = request,
        )

        return UpsertProductPrepackSettingsResponse(productPrepackSettings = productPrepackSettings)
    }
}
