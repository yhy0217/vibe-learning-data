package com.faire.shop_integration.shopify_sales_channel

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.Product.LifecycleState
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.settings.ShopIntegrationSetting.TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.RESOURCE_FEEDBACK_REQUIRES_ACTION_STATE
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.RESOURCE_FEEDBACK_SUCCESS_STATE
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Covers the full real pipeline from a product-update event through the Hibernate listener, the debounced job,
 * and the handler, to the feedback actually posted to Shopify. The listener's own "did the right property
 * change" wiring is covered more cheaply by
 * [ShopifyProductResourceFeedbackFaireBrandProductHibernateListenerComponentTest]; this class stays at the
 * integration level because it is the only test proving the real handoff between the listener, the debounced
 * job queue, and the Shopify client end-to-end.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
@MiskTest(startService = true)
@Singleton
internal class ShopifyProductResourceFeedbackFaireBrandProductHibernateListenerTest @Inject constructor() {
    @MiskTestModule
    internal val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var automaticProductOptionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(TRIGGER_POST_SHOPIFY_PRODUCT_RESOURCE_FEEDBACK_DEBOUNCE_MINUTES, 2)
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = false) }
    }

    @Test
    fun `when a product is created with a non-published lifecycle state, then requires action feedback is sent to Shopify`() {
        val (shopifyProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )

        serviceEventFixture.createProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
            lifecycleState = LifecycleState.DRAFT,
        )

        clock.advance(3, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNotNull()
        assertThat(feedback!!.state).isEqualTo(RESOURCE_FEEDBACK_REQUIRES_ACTION_STATE)
        assertThat(feedback.messages).containsExactly("Product is not published on Faire.")
    }

    @Test
    fun `when a matched product lifecycle state changes to non-published via event, then requires action feedback is sent to Shopify`() {
        val (shopifyProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        serviceEventFixture.createProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
            lifecycleState = LifecycleState.PUBLISHED,
        )

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(lifecycleState = LifecycleState.SOFT_DELETED)
        }

        clock.advance(3, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNotNull()
        assertThat(feedback!!.state).isEqualTo(RESOURCE_FEEDBACK_REQUIRES_ACTION_STATE)
        assertThat(feedback.messages).containsExactly("Product is not published on Faire.")
    }

    @Test
    fun `when a matched product lifecycle state changes to published via event, then success feedback is sent to Shopify`() {
        val (shopifyProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        serviceEventFixture.createProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
            lifecycleState = LifecycleState.PUBLISHED,
        )

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(lifecycleState = LifecycleState.SOFT_DELETED)
        }

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(lifecycleState = LifecycleState.PUBLISHED)
        }

        clock.advance(3, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNotNull()
        assertThat(feedback!!.state).isEqualTo(RESOURCE_FEEDBACK_SUCCESS_STATE)
        assertThat(feedback.messages).isEmpty()
    }

    @Test
    fun `when a matched product is updated without lifecycle state change, then no feedback is sent to Shopify`() {
        val (shopifyProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        serviceEventFixture.createProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(name = "Updated Product Name")
        }

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNull()
    }

    @Test
    fun `when the status sync feature is disabled, then no feedback is sent to Shopify`() {
        val (shopifyProduct, faireProduct) = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        serviceEventFixture.createProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
            lifecycleState = LifecycleState.PUBLISHED,
        )

        shopifyClient.resetProductResourceFeedback(shopifyProduct.id!!.toString())
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801, false)

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(lifecycleState = LifecycleState.SOFT_DELETED)
        }

        val feedback = shopifyClient.getProductResourceFeedback(shopifyProduct.id!!.toString())
        assertThat(feedback).isNull()
    }
}
