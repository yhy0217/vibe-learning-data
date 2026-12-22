package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest
import com.faire.shop_integration.ProductAutoCreationAndStatusSyncMigrationStage.IMPORT_PREFERENCE_SETUP_FINISHED
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.ShopifySalesChannelBannerType.SUCCESSFUL_INSTALLATION
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBannerService
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.MerchantScopedShopifyClientFactory
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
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
internal class ShopifySalesChannelBannerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var shopifySalesChannelBannerService: ShopifySalesChannelBannerService

    @Inject
    private lateinit var linkScoping: BrandLinkScoping

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    private val shopifyStoreId = "fake-shopify-id"

    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        shopifyClient = merchantScopedShopifyClientFactory.create(shopifyStoreId)
    }

    @Test
    fun `show, dismiss and reset SUCCESSFUL_INSTALLATION banner when the new product publishing flow is enabled`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        assertThat(brandsPosTester.getBrandAutoCreationAndStatusSyncReleaseStatus().isReleased).isTrue()

        val brandLinkToken = brandsPosTester.brandLinkToken
        val brandToken = brandsPosTester.brandToken

        linkScoping.inTokenScopedContext(brandLinkToken!!, false) {
            // Banner should be shown after successful installation
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isTrue()
            shopifySalesChannelBannerService.dismissBanner(clock.currentTimeMillis(), SUCCESSFUL_INSTALLATION)
            // Banner should not be shown after dismissal
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isFalse()
        }

        // unlink and relink to brand
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            // Banner should be shown after successful installation
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isTrue()
            shopifySalesChannelBannerService.dismissBanner(clock.currentTimeMillis(), SUCCESSFUL_INSTALLATION)
            // Banner should not be shown after dismissal
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isFalse()
        }

        // uninstall app, reinstall app and relink brand
        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            // Banner should be shown after successful installation and relinking
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isTrue()
        }
    }

    @Test
    fun `SUCCESSFUL_INSTALLATION should never be shown when the new product publishing flow is disabled`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        assertThat(brandsPosTester.getBrandAutoCreationAndStatusSyncReleaseStatus().isReleased).isFalse()

        val brandLinkToken = brandsPosTester.brandLinkToken

        linkScoping.inTokenScopedContext(brandLinkToken!!, false) {
            // Banner should not be shown after successful installation
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isFalse()
        }

        // unlink relink to brand
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            // Banner should not be shown after successful installation after relinking
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isFalse()
        }
    }

    @Test
    fun `SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION should not be shown when the feature is not released yet`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        assertThat(brandsPosTester.getBrandAutoCreationAndStatusSyncReleaseStatus().isReleased).isFalse()
        assertThat(brandsPosTester.getBrandAutoCreationAndStatusSyncReleaseStatus().releaseStatusBucket).isEqualTo(
            GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.EXISTING_INTEGRATIONS,
        )

        val brandLinkToken = brandsPosTester.brandLinkToken

        linkScoping.inTokenScopedContext(brandLinkToken!!, false) {
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(ShopifySalesChannelBannerType.SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION)).isFalse()
        }
    }

    @Test
    fun `SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION should not be shown for new brands with feature released`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        assertThat(brandsPosTester.getBrandAutoCreationAndStatusSyncReleaseStatus().isReleased).isTrue()
        assertThat(brandsPosTester.getBrandAutoCreationAndStatusSyncReleaseStatus().releaseStatusBucket).isEqualTo(
            GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.NEW_INTEGRATIONS,
        )

        val brandLinkToken = brandsPosTester.brandLinkToken

        linkScoping.inTokenScopedContext(brandLinkToken!!, false) {
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(ShopifySalesChannelBannerType.SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION)).isFalse()
        }
    }

    @Test
    fun `SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION should be shown for existing migrated brands`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        assertThat(brandsPosTester.getBrandAutoCreationAndStatusSyncReleaseStatus().isReleased).isFalse()

        val brandLinkToken = brandsPosTester.brandLinkToken

        brandsPosTester.completeBrandProductAutoCreationAndStatusSyncMigrationStage(
            request = ProductAutoCreationAndStatusSyncCompleteMigrationStageRequest(
                stageToComplete = IMPORT_PREFERENCE_SETUP_FINISHED,
                importProductsToFaireAs = PUBLISHED,
            ),
        )

        linkScoping.inTokenScopedContext(brandLinkToken!!, false) {
            // SUCCESSFUL_INSTALLATION should not be shown after successful migration
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isFalse()
            // SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION should be shown after successful migration
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(ShopifySalesChannelBannerType.SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION)).isTrue()
        }

        // unlink and relink to brand
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = shopifyStoreId,
        )
        linkScoping.inTokenScopedContext(brandLinkToken, false) {
            // SUCCESSFUL_INSTALLATION should be shown after successful installation
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(SUCCESSFUL_INSTALLATION)).isTrue()
            // SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION should not be shown after successful installation
            assertThat(shopifySalesChannelBannerService.shouldShowBanner(ShopifySalesChannelBannerType.SUCCESSFUL_PRODUCT_AUTO_PUBLISHING_MIGRATION)).isFalse()
        }
    }
}
