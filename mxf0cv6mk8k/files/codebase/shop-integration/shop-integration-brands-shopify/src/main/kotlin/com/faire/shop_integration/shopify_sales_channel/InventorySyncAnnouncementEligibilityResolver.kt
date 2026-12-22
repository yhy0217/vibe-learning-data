package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.MIRROR_POS

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal object InventorySyncAnnouncementEligibilityResolver {
    fun isEligibleForInventorySyncAnnouncement(
        hasActiveShopifyLink: Boolean,
        isUntrackedInventoryHandlingReleased: Boolean,
        isOutOfStockPolicySyncReleased: Boolean,
        untrackedInventoryHandling: UntrackedInventoryHandling?,
        outOfStockPolicySync: Boolean,
    ): Boolean {
        return hasActiveShopifyLink &&
            (isUntrackedInventoryHandlingReleased || isOutOfStockPolicySyncReleased) &&
            !hasAdoptedAllInventorySyncOptions(untrackedInventoryHandling, outOfStockPolicySync)
    }

    private fun hasAdoptedAllInventorySyncOptions(
        untrackedInventoryHandling: UntrackedInventoryHandling?,
        outOfStockPolicySync: Boolean,
    ): Boolean {
        return untrackedInventoryHandling == MIRROR_POS && outOfStockPolicySync
    }
}
