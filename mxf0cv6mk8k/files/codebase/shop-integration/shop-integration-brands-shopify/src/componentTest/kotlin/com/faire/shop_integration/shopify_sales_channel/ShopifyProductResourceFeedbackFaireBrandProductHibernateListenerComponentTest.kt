package com.faire.shop_integration.shopify_sales_channel

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product.LifecycleState
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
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

/**
 * Covers the Hibernate wiring of [ShopifyProductResourceFeedbackFaireBrandProductHibernateListener]: that it
 * correctly detects a `lifecycle_state2` change and triggers [ShopifyProductResourceFeedbackService], and ignores
 * unrelated property changes. The resulting feedback content (success/requires-action state and message) is
 * covered separately by [ShopifyProductNotPublishedOnFaireResourceFeedbackGeneratorTest] and
 * [PostShopifyProductResourceFeedbackJobHandlerTest]; this test only proves the listener fires at the right time.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
internal class ShopifyProductResourceFeedbackFaireBrandProductHibernateListenerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var automaticProductOptionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = false) }
    }

    @Test
    fun `should publish feedback job when lifecycle_state changes on update`() {
        val faireProduct = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        ).faireProduct
        serviceEventFixture.createProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(lifecycleState = LifecycleState.SOFT_DELETED)
        }

        assertThat(jobPublisher.publishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()).hasSize(1)
    }

    @Test
    fun `should not publish feedback job when non-lifecycle_state properties change`() {
        val faireProduct = automaticProductOptionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        ).faireProduct
        serviceEventFixture.createProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        serviceEventFixture.updateProduct(faireProduct.token!!.toToken()) { event ->
            event.copy(name = "Updated Product Name")
        }

        assertThat(jobPublisher.publishedJobs<TriggerPostShopifyProductResourceFeedbackJob>()).isEmpty()
    }
}
