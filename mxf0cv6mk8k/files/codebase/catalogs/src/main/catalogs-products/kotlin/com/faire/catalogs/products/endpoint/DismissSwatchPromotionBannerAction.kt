package com.faire.catalogs.products.endpoint

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.service.SwatchPromotionBannerDismisser
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.products.DismissSwatchPromotionBannerResponse
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Put
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SWATCHES)
@OpenForTesting
internal class DismissSwatchPromotionBannerAction @Inject constructor(
    private val swatchPromotionBannerDismisser: SwatchPromotionBannerDismisser,
) : WebAction {
    @Put("/api/catalogs/product/{product_token}/dismiss-swatch-promotion-banner")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER_EDITOR, UserRole.MAKER])
    @EndpointPriority(priority = Priority.EXTRA_LOW)
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun dismissSwatchPromotionBanner(
        @PathParam("product_token") productToken: String,
    ): DismissSwatchPromotionBannerResponse {
        swatchPromotionBannerDismisser.dismiss(productToken.toToken())
        return DismissSwatchPromotionBannerResponse()
    }
}
