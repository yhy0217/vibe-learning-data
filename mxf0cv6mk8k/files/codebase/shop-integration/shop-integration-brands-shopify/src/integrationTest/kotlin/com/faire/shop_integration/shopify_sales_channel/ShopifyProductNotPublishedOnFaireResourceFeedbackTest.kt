package com.faire.shop_integration.shopify_sales_channel

import com.faire.catalogs.products.updateProduct
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopIntegrationSetting.TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.RESOURCE_FEEDBACK_REQUIRES_ACTION_STATE
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.RESOURCE_FEEDBACK_SUCCESS_STATE
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyProductNotPublishedOnFaireResourceFeedbackTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }
        settingsMutator.writeSingleValue(
            TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES,
            2,
        )
    }

    @Test
    fun `when the feature is enabled, and a product is created as draft on Faire, then a requires action feedback is sent to Shopify`() {
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.DRAFT) }

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        // ensure product was created on Faire as draft
        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProduct.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
        pullFaireProductUpdates()
        clock.advance(3, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNotNull()
        assertThat(feedback!!.state).isEqualTo(RESOURCE_FEEDBACK_REQUIRES_ACTION_STATE)
        assertThat(feedback.messages).containsExactly("Product is not published on Faire.")
    }

    @Test
    fun `when the feature is enabled, and a matched product is unpublished on Faire, then a requires action feedback is sent to Shopify`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        clock.advance(1, TimeUnit.MINUTES)

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        unpublishFaireProduct(faireProduct.token!!)
        pullFaireProductUpdates()
        clock.advance(3, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNotNull()
        assertThat(feedback!!.state).isEqualTo(RESOURCE_FEEDBACK_REQUIRES_ACTION_STATE)
        assertThat(feedback.messages).containsExactly("Product is not published on Faire.")
    }

    @Test
    fun `when the feature is enabled, and a matched product is published on Faire, then a success feedback is sent to Shopify`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        clock.advance(1, TimeUnit.MINUTES)

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        unpublishFaireProduct(faireProduct.token!!)
        pullFaireProductUpdates()

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken<PRODUCT>()) { event ->
            event.copy(lifecycleState = Product.LifecycleState.PUBLISHED)
        }

        pullFaireProductUpdates()
        clock.advance(3, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNotNull()
        assertThat(feedback!!.state).isEqualTo(RESOURCE_FEEDBACK_SUCCESS_STATE)
        assertThat(feedback.messages).isEmpty()
    }

    @Test
    fun `when the feature is enabled, and a matched product is updated on Faire but its lifecycle state hasn't changed, then no feedback is sent to Shopify`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        pullFaireProductUpdates()

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken<PRODUCT>()) { event ->
            event.copy(name = "Updated Product Name")
        }

        pullFaireProductUpdates()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNull()
    }

    @Test
    fun `when the feature is disabled, and a matched product is unpublished on Faire, no feedback is sent to Shopify`() {
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(1L).copy(status = ShopifyProduct.Status.active))
        }

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        unpublishFaireProduct(faireProduct.token!!)
        pullFaireProductUpdates()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNull()
    }

    private fun pullFaireProductUpdates() {
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken, syncAll = true))
    }

    private fun unpublishFaireProduct(productToken: String) {
        serviceEventFixture.updateProduct(productToken.toToken<PRODUCT>()) { event ->
            event.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }
    }
}
