package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetShopifySalesChannelAppSummaryResponse
import com.faire.shop_integration.authentication.shopify.ShopifyJwtAuthenticator
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetShopifySalesChannelAppSummaryAction @Inject constructor(
    private val shopifySalesChannelService: ShopifySalesChannelService,
    private val shopifyJwtAuthenticator: ShopifyJwtAuthenticator,
) : WebAction {
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/app-summary")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Unauthenticated
    fun getAppSummary(): GetShopifySalesChannelAppSummaryResponse {
        val shopifyStoreId = shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp()
        return handleRequest(shopifyStoreId)
    }

    @VisibleForTesting
    fun handleRequest(shopifyStoreId: ShopifyStoreId): GetShopifySalesChannelAppSummaryResponse {
        val appSummary = shopifySalesChannelService.getAppSummary(shopifyStoreId)
        val shopifyBrandInboundApplicationInfo = appSummary.brandInboundApplicationInfo?.let {
            GetShopifySalesChannelAppSummaryResponse.BrandInboundApplicationInfo(
                brandInboundApplicationStatus = it.brandInboundApplicationStatus,
                brandInboundApplicationWaitlistedReason = it.brandInboundApplicationWaitlistedReason,
                brandApplicationName = it.brandApplicationName,
            )
        }

        return GetShopifySalesChannelAppSummaryResponse(
            appInstallationStatus = appSummary.appInstallationStatus,
            shopifyBrandInboundApplicationInfo = shopifyBrandInboundApplicationInfo,
        )
    }
}
