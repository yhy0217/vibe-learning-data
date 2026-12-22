package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.RetailerPosBrandLinkSettings.UntrackedInventoryHandling.IGNORE
import com.faire.shop_integration.RetailerPosBrandLinkSettings.UntrackedInventoryHandling.MIRROR_POS
import com.faire.shop_integration.ShopifySalesChannelBannerType.INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InventorySyncAnnouncementBannerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, true)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, true)
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `banner is listed until the app dismisses it`() {
        assertThat(isBannerListed()).isTrue()

        brandsPosTester.dismissShopifySalesChannelBanner(clock.currentTimeMillis(), INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL)

        assertThat(isBannerListed()).isFalse()
        assertThat(brandsPosTester.checkShopifyBannerDismissal(INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL).isDismissed)
            .isTrue()
    }

    @Test
    fun `banner is listed when only one toggle is on`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)

        assertThat(isBannerListed()).isTrue()
    }

    @Test
    fun `banner is not listed when both toggles are off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)

        assertThat(isBannerListed()).isFalse()
    }

    @Test
    fun `banner stays listed when only one option is adopted`() {
        brandsPosTester.updateBrandSettings { it.copy(untrackedInventoryHandling = MIRROR_POS, outOfStockPolicySync = false) }
        assertThat(isBannerListed()).isTrue()

        brandsPosTester.updateBrandSettings { it.copy(untrackedInventoryHandling = IGNORE, outOfStockPolicySync = true) }
        assertThat(isBannerListed()).isTrue()
    }

    @Test
    fun `banner is not listed once both options are adopted`() {
        brandsPosTester.updateBrandSettings { it.copy(untrackedInventoryHandling = MIRROR_POS, outOfStockPolicySync = true) }

        assertThat(isBannerListed()).isFalse()
    }

    @Test
    fun `banner returns when an adopted option is turned back off`() {
        brandsPosTester.updateBrandSettings { it.copy(untrackedInventoryHandling = MIRROR_POS, outOfStockPolicySync = true) }

        brandsPosTester.updateBrandSettings { it.copy(outOfStockPolicySync = false) }

        assertThat(isBannerListed()).isTrue()
    }

    @Test
    fun `dismissed banner stays hidden after options change`() {
        brandsPosTester.dismissShopifySalesChannelBanner(clock.currentTimeMillis(), INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL)

        brandsPosTester.updateBrandSettings { it.copy(untrackedInventoryHandling = MIRROR_POS, outOfStockPolicySync = true) }
        brandsPosTester.updateBrandSettings { it.copy(outOfStockPolicySync = false) }

        assertThat(isBannerListed()).isFalse()
    }

    private fun isBannerListed(): Boolean {
        return INVENTORY_SYNC_ANNOUNCEMENT_SALES_CHANNEL in brandsPosTester.getShopifySalesChannelBanners()
    }
}
