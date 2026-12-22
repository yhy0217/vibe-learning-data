package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.shop_integration.GetSyncTimesRequest
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerTask
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherConfig
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerTask
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerConfig
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerTask
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerConfig
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterTask
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerTask
import com.faire.tasks.TestTaskRunner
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
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class GetShopifyBrandSyncTimesActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var getShopifyBrandSyncJobTimesAction: GetShopifyBrandSyncTimesAction

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: String

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken.id
    }

    @Test
    fun `invalid token returns no data`() {
        val response = getShopifyBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(token = "b_fake"))
        assertThat(response.syncTimesByIdentifier).isEmpty()
    }

    @Test
    fun `unlinked token returns no data`() {
        brandsPosTester.unlinkPos()
        val response = getShopifyBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(brandToken))
        assertThat(response.syncTimesByIdentifier).isEmpty()
    }

    @Test
    fun `has metrics with partial iterators`() {
        val response = getShopifyBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(brandToken))
        val timestampIterators = response.syncTimesByIdentifier.values.map { it.timestampIterator }

        assertThat(timestampIterators).containsNull()
        assertThat(timestampIterators.mapNotNull { it?.name }).containsExactlyInAnyOrder(
            "ShopifyProductPuller",
            "ShopifyLocationPuller",
        )
    }

    @Test
    fun `has metrics for all iterators `() {
        // run a bunch of jobs
        val jobRunTime = clock.currentInstant()

        // faire brand
        taskRunner.runTask<FaireBrandOrderPullerTask>()

        // pos_link
        taskRunner.runTask<ShopifyProductPullerTask>()
        taskRunner.runTask<ShopifyProductDeleterTask>()
        taskRunner.runTask<ShopifyOrderPullerTask>()
        taskRunner.runTask<ShopifyLocationPullerTask>()
        taskRunner.runTask<ShopifyInventoryLevelPullerTask>()

        // brand_link
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val response = getShopifyBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(brandToken))

        // Keys
        assertThat(response.syncTimesByIdentifier.keys).containsExactlyInAnyOrder(
            ShopifyProductPullerConfig.uniqueIdentifierName,
            ShopifyProductDeleterConfig.uniqueIdentifierName,
            ShopifyOrderPullerConfig.uniqueIdentifierName,
            ShopifyLocationPullerConfig.uniqueIdentifierName,
            ShopifyInventoryLevelPullerConfig.uniqueIdentifierName,
            ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
        )

        // Values
        val timestampIterators = response.syncTimesByIdentifier.values.map { it.timestampIterator!! }
        assertThat(timestampIterators.map { it.name }).containsExactlyInAnyOrder(
            ShopifyProductPullerConfig.uniqueIdentifierName,
            ShopifyProductDeleterConfig.uniqueIdentifierName,
            ShopifyOrderPullerConfig.uniqueIdentifierName,
            ShopifyLocationPullerConfig.uniqueIdentifierName,
            ShopifyInventoryLevelPullerConfig.uniqueIdentifierName,
            ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
        )
        assertThat(timestampIterators).allMatch { it.lastRunAt == jobRunTime.toEpochMilli() }

        assertThat(response.syncTimesByIdentifier.values).allMatch { syncTimes -> syncTimes.isEnabled!! }
        assertThat(response.syncTimesByIdentifier.values).allMatch { syncTimes -> syncTimes.jobRunIntervalSeconds != null }
    }
}
