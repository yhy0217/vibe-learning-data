package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.shopify_sales_channel.TriggerPostShopifyProductResourceFeedbackJob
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class FaireBrandProductPersistorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `when a new product meant to be published is pulled from Shopify, TriggerPostShopifyProductResourceFeedbackJob is published exactly once`() {
        brandsPosTester.setImportProductsToFaireAs(
            BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED,
        )

        val shopifyClient = brandsPosTester.getShopifyClient()
        val newShopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))

        shopifyClient.resetProductResourceFeedback(newShopifyProduct.id!!.toString())
        jobPublisher.clearJobs<TriggerPostShopifyProductResourceFeedbackJob>()

        brandsPosTester.runShopifyProductPullTasks()

        val feedbackJobs = jobPublisher.publishedJobsCount<TriggerPostShopifyProductResourceFeedbackJob>()
        assertThat(feedbackJobs).isEqualTo(1)
    }
}
