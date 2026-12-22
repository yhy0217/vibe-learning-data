package com.faire.shop_integration.faire.brand.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.GetSyncTimesRequest
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerTask
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherConfig
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherTask
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.buildConfiguredFaireProduct
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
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
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class GetFaireBrandSyncTimesActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider:
        Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var getFaireBrandSyncJobTimesAction: GetFaireBrandSyncTimesAction

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().skipLinking().buildBrandTester()
    }

    @Test
    fun `invalid token is no data`() {
        val response = getFaireBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(token = "b_fake"))
        assertThat(response.syncTimesByIdentifier).isEmpty()
    }

    @Test
    fun `unlinked token is no data`() {
        val response = getFaireBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(brandsPosTester.brandToken.id))
        assertThat(response.syncTimesByIdentifier).isEmpty()
    }

    @Test
    fun `has metrics with partial iterators`() {
        createFaireProduct()
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)

        val response = getFaireBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(brandsPosTester.brandToken.id))
        val timestampIterators = response.syncTimesByIdentifier.values.map { it.timestampIterator }

        assertThat(response.syncTimesByIdentifier.keys).containsExactlyInAnyOrder(
            FaireBrandOrderPullerConfig.uniqueIdentifierName,
            FaireBrandInventoryPusherConfig.uniqueIdentifierName,
            FaireBrandFulfillmentPusherConfig.uniqueIdentifierName,
        )
        assertThat(timestampIterators).containsOnlyNulls()
    }

    @Test
    fun `has metrics for all iterators `() {
        // add fake data so timestamp iterators move
        val shopifyLocation = shopifyClient.addLocation("location 1")
        val faireProduct = createFaireProduct()
        val faireProductOption = faireProduct.options.single()
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireProductOption.brandCode,
                    ),
                ),
            ),
        )
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyProduct.variants.first().inventoryItemId!!,
            available = 10L,
            locationId = shopifyLocation.id!!,
        )

        // run a bunch of jobs
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        brandsPosTester.toggleInventorySyncSetting(syncInventory = true)
        brandsPosTester.toggleAutomaticSkuMatching(automaticSkuMatching = false)
        brandsPosTester.toggleAutomaticSkuMatching(automaticSkuMatching = true)
        clock.advance(1, TimeUnit.DAYS)

        val jobRunTime = clock.currentInstant()
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyProduct.variants.first().inventoryItemId!!,
            available = 100L,
            locationId = shopifyLocation.id!!,
        )
        taskRunner.runTask<ShopifyInventoryLevelPullerTask>()
        // faire brand
        val product = createFaireProduct()
        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
            ),
        )
        taskRunner.runTask<FaireBrandOrderPullerTask>()
        taskRunner.runTask<FaireBrandInventoryPusherTask>()
        jobPublisher.publish(FaireBrandFulfillmentPusherJob(identifierToken = brandsPosTester.brandToken, syncAll = false))
        jobPublisher.runJobs(true)

        val response = getFaireBrandSyncJobTimesAction.getSyncTimes(GetSyncTimesRequest(brandsPosTester.brandToken.id))

        // Keys
        val expectedKeys = listOf(
            FaireBrandOrderPullerConfig.uniqueIdentifierName,
            FaireBrandInventoryPusherConfig.uniqueIdentifierName,
            FaireBrandFulfillmentPusherConfig.uniqueIdentifierName,
        )
        assertThat(response.syncTimesByIdentifier.keys)
            .describedAs("sync times keys should include all Faire brand sync configs")
            .containsExactlyInAnyOrderElementsOf(expectedKeys)

        val timestampIterators = response.syncTimesByIdentifier.values.map { it.timestampIterator }
        val ranJobIteratorNames = listOf(
            FaireBrandOrderPullerConfig.uniqueIdentifierName,
            FaireBrandInventoryPusherConfig.uniqueIdentifierName,
        )
        assertThat(timestampIterators.mapNotNull { it?.name })
            .describedAs("timestamp iterator names for sync configs that have iterators")
            .containsExactlyInAnyOrderElementsOf(ranJobIteratorNames)
        assertThat(timestampIterators).hasSize(3)
        assertThat(timestampIterators.filterNotNull()).hasSize(2)

        val iteratorsForJobsWeRan = timestampIterators.filterNotNull().filter { it.name in ranJobIteratorNames }
        assertThat(iteratorsForJobsWeRan).hasSize(2)
        assertThat(iteratorsForJobsWeRan).allMatch { it.lastRunAt == jobRunTime.toEpochMilli() }

        assertThat(response.syncTimesByIdentifier.values).allMatch { syncTimes -> syncTimes.isEnabled!! }
        assertThat(response.syncTimesByIdentifier.values).allMatch { syncTimes -> syncTimes.jobRunIntervalSeconds != null }
    }

    private fun createFaireProduct(): Product {
        return productBuilderProvider.buildConfiguredFaireProduct(brandsPosTester.brandToken)
    }
}
