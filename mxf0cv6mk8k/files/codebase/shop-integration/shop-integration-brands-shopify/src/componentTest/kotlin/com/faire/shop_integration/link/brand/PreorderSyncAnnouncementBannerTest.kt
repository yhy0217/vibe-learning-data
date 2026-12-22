package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.PreorderSyncSettings
import com.faire.shop_integration.ShopifySalesChannelBannerType.PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL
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
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncAnnouncementBannerTest {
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
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `banner is listed until the app dismisses it`() {
        assertThat(isBannerListed()).isTrue()

        brandsPosTester.dismissShopifySalesChannelBanner(clock.currentTimeMillis(), PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL)

        assertThat(isBannerListed()).isFalse()
        assertThat(brandsPosTester.checkShopifyBannerDismissal(PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL).isDismissed)
            .isTrue()
    }

    @Test
    fun `banner is not listed when the preorder sync toggle is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)

        assertThat(isBannerListed()).isFalse()
    }

    @Test
    fun `banner is not listed once the brand saved preorder sync settings`() {
        brandsPosTester.updateBrandSettings { currentSettings ->
            currentSettings.copy(
                preorderSyncSettings = PreorderSyncSettings(
                    preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
                ),
            )
        }

        assertThat(isBannerListed()).isFalse()
    }

    private fun isBannerListed(): Boolean {
        return PREORDER_SYNC_ANNOUNCEMENT_SALES_CHANNEL in brandsPosTester.getShopifySalesChannelBanners()
    }
}
