package com.faire.shop_integration.link

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
internal class BrandRelinkTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `relinking brand link resets inventory sync and price sync setting, and does not reset push orders and automatic sku matching when disconnecting via UnlinkFaireBrandFromShopifySalesChannelAction`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        val brandLinkId = brandsPosTester.getBrandLinkId()

        clock.advance(42, TimeUnit.DAYS)
        toggleBrandAutomatedSettings(
            brandsPosTester = brandsPosTester,
            pushOrders = true,
            inventorySync = true,
            automaticSkuMatching = true,
            pushPrices = true,
        )

        brandsPosTester.unlinkShopifySalesChannel()

        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = true,
            inventorySync = false,
            automaticSkuMatching = true,
            pushPrices = false,
        )

        clock.advance(42, TimeUnit.DAYS)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = true,
            inventorySync = false,
            automaticSkuMatching = true,
            pushPrices = false,
        )

        clock.advance(42, TimeUnit.DAYS)

        // Test case where all settings are off
        toggleBrandAutomatedSettings(
            brandsPosTester = brandsPosTester,
            pushOrders = false,
            inventorySync = false,
            automaticSkuMatching = false,
            pushPrices = false,
        )

        brandsPosTester.unlinkShopifySalesChannel()

        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = false,
            inventorySync = false,
            automaticSkuMatching = false,
            pushPrices = false,
        )

        clock.advance(42, TimeUnit.DAYS)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = false,
            inventorySync = false,
            automaticSkuMatching = false,
            pushPrices = false,
        )
    }

    @Test
    fun `relinking brand link resets inventory sync and price sync setting, and does not reset push orders and automatic sku matching when disconnecting via uninstalling the Sales Channel App`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        val brandLinkId = brandsPosTester.getBrandLinkId()

        clock.advance(42, TimeUnit.DAYS)
        toggleBrandAutomatedSettings(
            brandsPosTester = brandsPosTester,
            pushOrders = true,
            inventorySync = true,
            automaticSkuMatching = true,
            pushPrices = true,
        )

        shopifyWebhookService.toggleWebhooks(enable = true)
        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()

        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = true,
            inventorySync = false,
            automaticSkuMatching = true,
            pushPrices = false,
        )

        clock.advance(42, TimeUnit.DAYS)
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = true,
            inventorySync = false,
            automaticSkuMatching = true,
            pushPrices = false,
        )

        clock.advance(42, TimeUnit.DAYS)

        // Test case where all settings are off
        toggleBrandAutomatedSettings(
            brandsPosTester = brandsPosTester,
            pushOrders = false,
            inventorySync = false,
            automaticSkuMatching = false,
            pushPrices = false,
        )

        shopifyWebhookService.toggleWebhooks(enable = true)
        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()

        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = false,
            inventorySync = false,
            automaticSkuMatching = false,
            pushPrices = false,
        )

        clock.advance(42, TimeUnit.DAYS)
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        assertBrandSettings(
            brandLinkId = brandLinkId,
            pushOrders = false,
            inventorySync = false,
            automaticSkuMatching = false,
            pushPrices = false,
        )
    }

    private fun toggleBrandAutomatedSettings(
        brandsPosTester: BrandsPosTester,
        pushOrders: Boolean,
        inventorySync: Boolean,
        automaticSkuMatching: Boolean,
        pushPrices: Boolean,
    ) {
        val newSettings = brandsPosTester.getBrandSettings().copy(
            push_orders = pushOrders,
            inventory_sync = inventorySync,
            automatic_sku_matching = automaticSkuMatching,
            pushPrices = pushPrices,
        )
        brandsPosTester.updateBrandSettings(RetailerPosUpdateBrandSettingsRequest(newSettings))
    }

    private fun assertBrandSettings(
        brandLinkId: Id<DbBrandLink>,
        pushOrders: Boolean,
        inventorySync: Boolean,
        automaticSkuMatching: Boolean,
        pushPrices: Boolean,
    ) {
        // We expect pushOrdersEnableAt to be null if pushOrders is false
        val pushOrdersEnableAtIsNull = !pushOrders

        val (brandSettings, pushOrdersEnabledAt) = transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.getRetailerPosBrandLinkSettings(session, gson) to dbBrandLink.push_orders_enabled_at
        }
        with(brandSettings) {
            assertThat(push_orders).isEqualTo(pushOrders)
            assertThat(inventory_sync).isEqualTo(inventorySync)
            assertThat(automatic_sku_matching).isEqualTo(automaticSkuMatching)
            assertThat(this.pushPrices).isEqualTo(pushPrices)
        }
        assertThat(pushOrdersEnabledAt == null).isEqualTo(pushOrdersEnableAtIsNull)
    }
}
