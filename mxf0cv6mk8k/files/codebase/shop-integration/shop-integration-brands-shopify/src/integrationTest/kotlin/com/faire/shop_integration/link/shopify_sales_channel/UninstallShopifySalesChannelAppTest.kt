package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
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

private const val SHOPIFY_MERCHANT_ID = "fake-shopify-id"
private val SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(SHOPIFY_MERCHANT_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UninstallShopifySalesChannelAppTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var merchantScopedShopifyClientFactory: MerchantScopedShopifyClientFactory

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    private lateinit var shopifyClient: FakeShopifyClient

    @BeforeEach
    fun setup() {
        jobPublisher.runJobs(true)

        shopifyClient = merchantScopedShopifyClientFactory.create(SHOPIFY_MERCHANT_ID)
        shopifyWebhookService.toggleWebhooks(true)
    }

    @Test
    fun `app_uninstalled webhook is processed when brand account is not connected`() {
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                SHOPIFY_STORE_ID,
            )!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
        }
        // after installing the app we subscribe to the uninstall webhook
        assertThat(shopifyClient.getAllWebhooks().map { it.topic }).containsExactly("app/uninstalled")

        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()
        shopifyClient.unsubscribeAllWebhooks()

        // after processing app/uninstall webhook, no webhooks should be subscribed.
        assertThat(shopifyClient.getAllWebhooks()).isEmpty()

        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                SHOPIFY_STORE_ID,
            )!!
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.UNLINKED)
        }
    }

    @Test
    fun `app_uninstalled webhook is processed when brand account is connected in LINKING state`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .skipLinking()
            .buildBrandTester()
        shopifyAppLinker.installSalesChannelApp(SHOPIFY_MERCHANT_ID)
        // Disable job run for ShopifySalesChannelBrandSetupJob to simulate LINKING taking a long time.
        jobPublisher.runJobs(shouldRunJobs = false)
        val posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = SHOPIFY_MERCHANT_ID,
        )
        val brandLinkId = brandsPosTester.getBrandLinkId()

        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKING)
            assertThat(link_ref!!.pos_token).isEqualTo(posLinkToken.id)
            assertThat(link_ref!!.source).isEqualTo(SHOPIFY_SALES_CHANNEL_BRAND)
            assertThat(link_ref!!.type).isEqualTo(RetailerPosType.SHOPIFY)
            assertThat(settings!!.automatic_sku_matching!!).isTrue()
            assertThat(settings!!.push_orders!!).isTrue()
            assertThat(settings!!.inventory_sync!!).isFalse()
        }

        jobPublisher.runJobs(shouldRunJobs = true)
        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.UNLINKED)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.UNLINKED)
        }
    }

    @Test
    fun `app_uninstalled webhook is processed when brand account is connected in LINKED state`() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(SHOPIFY_MERCHANT_ID)
            .completeIntegrationOnboarding()
            .buildBrandTester()
        val brandLinkId = brandsPosTester.getBrandLinkId()

        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.LINKED)
            assertThat(link_ref!!.pos_token).isEqualTo(brandsPosTester.posLinkToken!!.id)
            assertThat(link_ref!!.source).isEqualTo(SHOPIFY_SALES_CHANNEL_BRAND)
            assertThat(link_ref!!.type).isEqualTo(RetailerPosType.SHOPIFY)
            assertThat(settings!!.automatic_sku_matching!!).isTrue()
            assertThat(settings!!.push_orders!!).isTrue()
            assertThat(settings!!.inventory_sync!!).isFalse()
        }

        shopifyClient.triggerUninstallApp(SHOPIFY_SALES_CHANNEL_APP)
        shopifyWebhookService.flushWebhookQueue()
        with(brandsPosTester.getSummary()) {
            assertThat(state).isEqualTo(PosLinkState.UNLINKED)
        }
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.UNLINKED)
        }
    }
}
