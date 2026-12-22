package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.get
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.ShopifySalesChannelBannerType.IMPORT_PRODUCTS_SALES_CHANNEL
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_INSTALLATION
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_MIGRATION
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetShopifySalesChannelBannersActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @Inject
    private lateinit var shopifySalesChannelBannerService: ShopifySalesChannelBannerService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, false)
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `return a list of banners when there are banners to show`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.get(brandsPosTester.getBrandLinkId())!!
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, SUCCESSFUL_MIGRATION)
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, SUCCESSFUL_INSTALLATION)
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, IMPORT_PRODUCTS_SALES_CHANNEL)
        }
        val banners = brandsPosTester.getShopifySalesChannelBanners()
        assertThat(banners).containsExactlyInAnyOrder(
            SUCCESSFUL_MIGRATION,
            SUCCESSFUL_INSTALLATION,
            IMPORT_PRODUCTS_SALES_CHANNEL,
        )
    }

    @Test
    fun `dismissed banners should be hidden`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.get(brandsPosTester.getBrandLinkId())!!
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, SUCCESSFUL_MIGRATION)
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, SUCCESSFUL_INSTALLATION)
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, IMPORT_PRODUCTS_SALES_CHANNEL)
        }
        val banners = brandsPosTester.getShopifySalesChannelBanners()
        assertThat(banners).containsExactlyInAnyOrder(
            SUCCESSFUL_MIGRATION,
            SUCCESSFUL_INSTALLATION,
            IMPORT_PRODUCTS_SALES_CHANNEL,
        )

        brandsPosTester.inBrandLinkScope {
            shopifySalesChannelBannerService.dismissBanner(clock.currentTimeMillis(), SUCCESSFUL_MIGRATION)
        }

        val bannersAfterDismissal = brandsPosTester.getShopifySalesChannelBanners()
        assertThat(bannersAfterDismissal).containsExactlyInAnyOrder(
            SUCCESSFUL_INSTALLATION,
            IMPORT_PRODUCTS_SALES_CHANNEL,
        )
    }

    @Test
    fun `return a empty list of banners when there are no banners to show`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.get(brandsPosTester.getBrandLinkId())!!
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, SUCCESSFUL_MIGRATION)
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, SUCCESSFUL_INSTALLATION)
            shopifySalesChannelBannerService.createOrResetBanner(session, dbBrandLink, IMPORT_PRODUCTS_SALES_CHANNEL)
        }
        val banners = brandsPosTester.getShopifySalesChannelBanners()
        assertThat(banners).containsExactlyInAnyOrder(
            SUCCESSFUL_MIGRATION,
            SUCCESSFUL_INSTALLATION,
            IMPORT_PRODUCTS_SALES_CHANNEL,
        )

        brandsPosTester.inBrandLinkScope {
            shopifySalesChannelBannerService.dismissBanner(clock.currentTimeMillis(), SUCCESSFUL_MIGRATION)
            shopifySalesChannelBannerService.dismissBanner(clock.currentTimeMillis(), SUCCESSFUL_INSTALLATION)
            shopifySalesChannelBannerService.dismissBanner(clock.currentTimeMillis(), IMPORT_PRODUCTS_SALES_CHANNEL)
        }

        val bannersAfterDismissal = brandsPosTester.getShopifySalesChannelBanners()
        assertThat(bannersAfterDismissal).isEmpty()
    }
}
