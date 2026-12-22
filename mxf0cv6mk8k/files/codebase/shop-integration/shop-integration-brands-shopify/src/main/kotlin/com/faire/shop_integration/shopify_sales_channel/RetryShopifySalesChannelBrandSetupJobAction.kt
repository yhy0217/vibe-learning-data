package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.LogRequest
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.RetryShopifySalesChannelBrandSetupJobResponse
import com.faire.shop_integration.link.brand.BrandLinkManager
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class RetryShopifySalesChannelBrandSetupJobAction @Inject constructor(
    private val brandLinkManager: BrandLinkManager,
) : WebAction {
    @Post("$API_BRAND_PATH/retry-brand-setup")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @LogRequest
    fun retryBrandSetup(): RetryShopifySalesChannelBrandSetupJobResponse {
        return handleRequest()
    }

    @Post("${WebConstants.SHOPIFY_SALES_CHANNEL_PATH}/retry-brand-setup")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    @LogRequest
    fun retrySetupJob(): RetryShopifySalesChannelBrandSetupJobResponse {
        return handleRequest()
    }

    @VisibleForTesting
    internal fun handleRequest(): RetryShopifySalesChannelBrandSetupJobResponse {
        brandLinkManager.retrySetupJob()
        return RetryShopifySalesChannelBrandSetupJobResponse()
    }
}
