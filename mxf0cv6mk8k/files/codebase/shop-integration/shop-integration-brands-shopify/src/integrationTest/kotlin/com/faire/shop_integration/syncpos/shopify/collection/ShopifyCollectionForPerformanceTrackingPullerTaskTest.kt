package com.faire.shop_integration.syncpos.shopify.collection

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PopulateBrandsShopifyDbSyncConfigs
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING)
internal class ShopifyCollectionForPerformanceTrackingPullerTaskTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var populateDbSyncConfigs: PopulateBrandsShopifyDbSyncConfigs

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var brandsPosTester1: BrandsPosTester
    private lateinit var brandsPosTester2: BrandsPosTester

    @BeforeEach
    fun setUp() {
        populateDbSyncConfigs.setup()
    }

    @Test
    fun `publishes a ShopifyCollectionForPerformanceTrackingPullerJob for each brand link`() {
        createTwoValidBrandPosTesters()
        taskRunner.runTask<ShopifyCollectionForPerformanceTrackingPullerTask>()

        assertThat(
            jobPublisher.takePublishedJobs<ShopifyCollectionForPerformanceTrackingPullerJob>()
                .map { it.identifierToken },
        ).containsExactlyInAnyOrder(brandsPosTester1.brandLinkToken!!, brandsPosTester2.brandLinkToken!!)
    }

    private fun createTwoValidBrandPosTesters() {
        brandsPosTester1 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("shopify-test-store-1")
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandsPosTester2 = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("shopify-test-store-2")
            .completeIntegrationOnboarding()
            .buildBrandTester()
    }
}
