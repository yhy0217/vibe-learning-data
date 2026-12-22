package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.toToken
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ResyncFaireBrandInventoryOnOrderCancellationJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        brandsPosTester.toggleInventorySyncSetting(true)
    }

    @Test
    fun `publishes inventory push job when feature flag enabled and inventory sync enabled`() {
        jobResultsTracker.trackResultsFor<ResyncFaireBrandInventoryOnOrderCancellationJob>()
        val canceledOrder = createCanceledOrderWithMatchedProducts()
        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        publishResyncJob(canceledOrder)

        val inventoryPushJobs = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        assertThat(inventoryPushJobs).hasSize(1)
        with(inventoryPushJobs.single()) {
            assertThat(triggeredBy).isEqualTo(FaireInventoryUpdater.InventoryPushType.ORDER_CANCELLED)
            assertThat(posProductOptionIds).hasSize(1)
        }
        assertResyncJobDone(canceledOrder)
    }

    @Test
    fun `skips when inventory sync not enabled`() {
        jobResultsTracker.trackResultsFor<ResyncFaireBrandInventoryOnOrderCancellationJob>()
        brandsPosTester.toggleInventorySyncSetting(false)

        val canceledOrder = createCanceledOrder()
        publishResyncJob(canceledOrder)

        assertNoInventoryPushJobsPublished()
        assertResyncJobSkipped("Inventory sync not enabled")
    }

    @Test
    fun `skips when order items have no matched POS product options`() {
        jobResultsTracker.trackResultsFor<ResyncFaireBrandInventoryOnOrderCancellationJob>()

        val canceledOrder = createCanceledOrder()
        publishResyncJob(canceledOrder)

        assertNoInventoryPushJobsPublished()
        assertResyncJobSkipped("No matched POS product options")
    }

    private fun createCanceledOrderWithMatchedProducts(): InternalBrandOrder {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()
        return createCanceledOrderForProduct(faireProduct.token!!, faireProduct.options[0].token!!)
    }

    private fun createCanceledOrder(): InternalBrandOrder {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        return createCanceledOrderForProduct(faireProduct.token!!, faireProduct.options[0].token!!)
    }

    private fun createCanceledOrderForProduct(
        productToken: String,
        productOptionToken: String,
    ): InternalBrandOrder = brandFaireInternalClient.createOrderWithDefaults(
        InternalBrandOrder(
            state = BrandOrder.State.CANCELED,
            items = listOf(
                InternalOrderItem(
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                ),
            ),
        ),
    )

    private fun publishResyncJob(order: InternalBrandOrder) {
        jobPublisher.publish(
            ResyncFaireBrandInventoryOnOrderCancellationJob(
                identifierToken = brandsPosTester.brandToken,
                brandOrderToken = order.token!!.toToken(),
                faireProductOptionTokens = order.items.mapNotNull { it.productOptionToken?.toToken() },
            ),
        )
    }

    private fun assertNoInventoryPushJobsPublished() {
        val inventoryPushJobs = jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()
        assertThat(inventoryPushJobs).isEmpty()
    }

    private fun assertResyncJobSkipped(expectedMessageSubstring: String) {
        val runResults = jobResultsTracker.getJobRunResults<ResyncFaireBrandInventoryOnOrderCancellationJob>()
        assertThat(runResults).isNotEmpty()
        val lastResult = runResults.last()
        assertThat(lastResult.state).isEqualTo(RunState.SKIPPED)
        assertThat(lastResult.message).contains(expectedMessageSubstring)
    }

    private fun assertResyncJobDone(order: InternalBrandOrder) {
        val runResults = jobResultsTracker.getJobRunResults<ResyncFaireBrandInventoryOnOrderCancellationJob>()
        assertThat(runResults).isNotEmpty()
        val lastResult = runResults.last()
        assertThat(lastResult.state).isEqualTo(RunState.DONE)
        assertThat(lastResult.message).contains(order.token!!)
    }
}
