package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetPosProductCountSummaryResponse
import com.faire.shop_integration.link.brand.BrandPosProductService
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting
import java.util.concurrent.TimeUnit

/**
 * Retrieve the count of active POS products on Faire that are published for a brand link.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class GetPosProductCountSummaryAction @Inject constructor(
    private val brandPosProductService: BrandPosProductService,
) : WebAction {
    @Get("$API_BRAND_PATH/product-count-summary")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @Deadline(1, TimeUnit.MINUTES)
    fun getBrandPosProductCountSummary(): GetPosProductCountSummaryResponse {
        return handleRequest()
    }

    @Get("$SHOPIFY_SALES_CHANNEL_PATH/product-count-summary")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @Deadline(1, TimeUnit.MINUTES)
    fun getPosProductCountSummary(): GetPosProductCountSummaryResponse {
        return handleRequest()
    }

    @VisibleForTesting
    internal fun handleRequest(): GetPosProductCountSummaryResponse {
        return brandPosProductService.getCountSummary()
    }
}
