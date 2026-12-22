package com.faire.shop_integration.shopify_sales_channel

import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.ShopifySalesChannelBannerType.INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.ShopifyBannerDismissalQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InventorySyncAnnouncementBannerVisibilityChecker @Inject constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
    private val settings: Settings,
) {
    fun shouldShowBanner(): Boolean {
        val brandToken = linkScoping.faireBrandToken
        val isUntrackedInventoryHandlingReleased = settings.get(brandToken, ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619)
        val isOutOfStockPolicySyncReleased = settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918)
        if (!isUntrackedInventoryHandlingReleased && !isOutOfStockPolicySyncReleased) {
            return false
        }

        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(linkScoping.brandLinkId)
            val dbDismissal = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
                session = session,
                brandLinkId = dbBrandLink.id,
                bannerType = INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL,
            )
            dbDismissal?.dismissedAt == null && InventorySyncAnnouncementEligibilityResolver.isEligibleForInventorySyncAnnouncement(
                hasActiveShopifyLink = dbBrandLink.isActive() && dbBrandLink.pos_link.posType == SHOPIFY,
                isUntrackedInventoryHandlingReleased = isUntrackedInventoryHandlingReleased,
                isOutOfStockPolicySyncReleased = isOutOfStockPolicySyncReleased,
                untrackedInventoryHandling = dbBrandLink.untrackedInventoryHandling,
                outOfStockPolicySync = dbBrandLink.outOfStockPolicySync,
            )
        }
    }
}
