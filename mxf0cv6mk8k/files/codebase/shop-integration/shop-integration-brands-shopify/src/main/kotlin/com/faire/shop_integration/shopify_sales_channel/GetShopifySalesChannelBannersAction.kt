package com.faire.shop_integration.shopify_sales_channel

import com.faire.BaseUrlSubdomain
import com.faire.api.Subdomain
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetShopifySalesChannelBannersResponse
import com.faire.shop_integration.ShopifySalesChannelBannerType.INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL
import com.faire.shop_integration.ShopifySalesChannelBannerType.PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.shop_integration.web.WebConstants.SHOPIFY_SALES_CHANNEL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.web.Get
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetShopifySalesChannelBannersAction @Inject constructor(
    private val shopifySalesChannelBannerService: ShopifySalesChannelBannerService,
    private val inventorySyncAnnouncementBannerVisibilityChecker: InventorySyncAnnouncementBannerVisibilityChecker,
    private val preorderSyncAnnouncementBannerVisibilityChecker: PreorderSyncAnnouncementBannerVisibilityChecker,
) : WebAction {
    @Get("$SHOPIFY_SALES_CHANNEL_PATH/banners")
    @Subdomain(BaseUrlSubdomain.SHOP_INTEGRATION)
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @Authenticated(services = ["shopify-sales-channel"])
    @ShopifySalesChannelAppScoping
    fun getBanners(): GetShopifySalesChannelBannersResponse {
        return GetShopifySalesChannelBannersResponse(
            banners = shopifySalesChannelBannerService.getBannersToShow() + listOfNotNull(
                INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL.takeIf { inventorySyncAnnouncementBannerVisibilityChecker.shouldShowBanner() },
                PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL.takeIf { preorderSyncAnnouncementBannerVisibilityChecker.shouldShowBanner() },
            ),
        )
    }
}
