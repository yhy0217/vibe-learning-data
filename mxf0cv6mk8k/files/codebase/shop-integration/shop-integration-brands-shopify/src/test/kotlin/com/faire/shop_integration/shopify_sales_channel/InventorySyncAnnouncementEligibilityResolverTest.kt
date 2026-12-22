package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.IGNORE
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.MIRROR_POS
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InventorySyncAnnouncementEligibilityResolverTest {
    @Test
    fun `not eligible when both toggles are off`() {
        assertThat(
            isEligible(isUntrackedInventoryHandlingReleased = false, isOutOfStockPolicySyncReleased = false),
        ).isFalse()
    }

    @Test
    fun `eligible when only the untracked inventory toggle is on`() {
        assertThat(
            isEligible(isUntrackedInventoryHandlingReleased = true, isOutOfStockPolicySyncReleased = false),
        ).isTrue()
    }

    @Test
    fun `eligible when only the out of stock policy toggle is on`() {
        assertThat(
            isEligible(isUntrackedInventoryHandlingReleased = false, isOutOfStockPolicySyncReleased = true),
        ).isTrue()
    }

    @Test
    fun `eligible when both toggles are on and nothing is adopted`() {
        assertThat(isEligible()).isTrue()
    }

    @Test
    fun `eligible when only untracked inventory is adopted`() {
        assertThat(isEligible(untrackedInventoryHandling = MIRROR_POS, outOfStockPolicySync = false)).isTrue()
    }

    @Test
    fun `eligible when only out of stock policy sync is adopted`() {
        assertThat(isEligible(untrackedInventoryHandling = IGNORE, outOfStockPolicySync = true)).isTrue()
    }

    @Test
    fun `not eligible when both options are adopted`() {
        assertThat(isEligible(untrackedInventoryHandling = MIRROR_POS, outOfStockPolicySync = true)).isFalse()
    }

    @Test
    fun `not eligible without an active Shopify link`() {
        assertThat(isEligible(hasActiveShopifyLink = false)).isFalse()
    }

    @Test
    fun `null untracked inventory handling counts as not adopted`() {
        assertThat(isEligible(untrackedInventoryHandling = null, outOfStockPolicySync = true)).isTrue()
    }

    private fun isEligible(
        hasActiveShopifyLink: Boolean = true,
        isUntrackedInventoryHandlingReleased: Boolean = true,
        isOutOfStockPolicySyncReleased: Boolean = true,
        untrackedInventoryHandling: UntrackedInventoryHandling? = null,
        outOfStockPolicySync: Boolean = false,
    ): Boolean {
        return InventorySyncAnnouncementEligibilityResolver.isEligibleForInventorySyncAnnouncement(
            hasActiveShopifyLink = hasActiveShopifyLink,
            isUntrackedInventoryHandlingReleased = isUntrackedInventoryHandlingReleased,
            isOutOfStockPolicySyncReleased = isOutOfStockPolicySyncReleased,
            untrackedInventoryHandling = untrackedInventoryHandling,
            outOfStockPolicySync = outOfStockPolicySync,
        )
    }
}
