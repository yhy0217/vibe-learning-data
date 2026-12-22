package com.faire.catalogs.products.prepacks.endpoint

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.ProductPrepackSettingsService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetProductPrepackSettingsResponse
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
@TagProductArea(ProductArea.PREPACKS)
@OpenForTesting
internal class GetProductPrepackSettingsAction @Inject constructor(
    private val productPrepackSettingsService: ProductPrepackSettingsService,
) : WebAction {

    @Docs("Returns the prepack settings for a product. If no settings exist, defaults to enableOpenSizingForUnpublishedPrePacks = true.")
    @Get("/api/catalogs/brand/{brand_token}/products/{product_token}/prepack-settings")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    @EndpointPriority(priority = Priority.NORMAL)
    fun getProductPrepackSettings(
        @PathParam("brand_token") brandToken: Token<BRAND>,
        @PathParam("product_token") productToken: Token<PRODUCT>,
    ): GetProductPrepackSettingsResponse {
        val productPrepackSettings = productPrepackSettingsService.getSettings(
            brandToken = brandToken,
            productToken = productToken,
        )

        return GetProductPrepackSettingsResponse(productPrepackSettings = productPrepackSettings)
    }
}
