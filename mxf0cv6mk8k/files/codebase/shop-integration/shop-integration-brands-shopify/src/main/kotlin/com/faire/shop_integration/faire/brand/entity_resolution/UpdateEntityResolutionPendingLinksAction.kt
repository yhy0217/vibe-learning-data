package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.BaseUrlSubdomain
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.Subdomain
import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksRequest
import com.faire.shop_integration.UpdateEntityResolutionPendingLinksResponse
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UpdateEntityResolutionPendingLinksAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
    private val linkScoping: BrandLinkScoping,
    private val settings: Settings,
    private val pendingLinkReviewer: EntityResolutionPendingLinkReviewer,
) : WebAction {

    @Post("$SHOPIFY_SALES_CHANNEL_PATH/entity-resolution/pending-links/update")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun updatePendingLinks(
        @RequestBody request: UpdateEntityResolutionPendingLinksRequest,
    ): UpdateEntityResolutionPendingLinksResponse {
        val decisions = UpdateEntityResolutionPendingLinksRequestValidator.toDecisions(request)
        brandLinkManager.verifyStateIsLinked()
        if (!settings.get(linkScoping.faireBrandToken, ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106)) {
            throw forbidden("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand")
        }
        pendingLinkReviewer.applyDecisions(decisions)
        return UpdateEntityResolutionPendingLinksResponse()
    }
}
