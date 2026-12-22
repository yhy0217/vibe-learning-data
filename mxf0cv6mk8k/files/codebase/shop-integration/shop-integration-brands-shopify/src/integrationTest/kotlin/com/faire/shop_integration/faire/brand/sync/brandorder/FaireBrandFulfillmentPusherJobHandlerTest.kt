package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyFulfillment
import com.faire.proto.shopify.ShopifyOrder
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosOrderQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyFulfillmentStatus
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class FaireBrandFulfillmentPusherJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        clock.advance(1, TimeUnit.DAYS)
        jobPublisher.runJobs(true)
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `orders with tracking number updated in last 60 days publish one PushSingleFaireBrandOrderFulfillmentJob per distinct pos_order_id`() {
        enableFulfillmentSyncToFaire()
        val shopifyOrder1 = shopifyClient.addOrder(
            ShopifyOrder(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1001L,
                        trackingCompany = "UPS",
                        trackingNumber = "1Z12345",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            ),
        )
        val shopifyOrder2 = shopifyClient.addOrder(
            ShopifyOrder(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1002L,
                        trackingCompany = "FedEx",
                        trackingNumber = "123456789",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        val posOrderIds = transactor.callPrimaryReadOnly { session ->
            listOf(
                PosOrderQueries.findByExternalIdOrNull(session, brandsPosTester.posLinkId!!, shopifyOrder1.id!!.toString())!!.id,
                PosOrderQueries.findByExternalIdOrNull(session, brandsPosTester.posLinkId!!, shopifyOrder2.id!!.toString())!!.id,
            )
        }

        runFulfillmentPusherJob(syncAll = false)

        val publishedJobs = jobPublisher.publishedJobs<PushSingleFaireBrandOrderFulfillmentJob>()
        assertThat(publishedJobs).hasSize(2)
        assertThat(publishedJobs.map { it.posOrderId }).containsExactlyInAnyOrderElementsOf(posOrderIds)
        for (job in publishedJobs) {
            assertThat(job.identifierToken).isEqualTo(brandsPosTester.brandLinkToken)
        }
    }

    @Test
    fun `orders without tracking number still publish one job per order for downstream to process`() {
        enableFulfillmentSyncToFaire()
        val shopifyOrder = shopifyClient.addOrder(
            ShopifyOrder(
                fulfillments = listOf(
                    ShopifyFulfillment(id = 1003L, status = ShopifyFulfillmentStatus.OPEN.value),
                ),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        val posOrderId = transactor.callPrimaryReadOnly { session ->
            PosOrderQueries.findByExternalIdOrNull(session, brandsPosTester.posLinkId!!, shopifyOrder.id!!.toString())!!.id
        }

        runFulfillmentPusherJob(syncAll = false)

        val publishedJobs = jobPublisher.publishedJobs<PushSingleFaireBrandOrderFulfillmentJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().posOrderId).isEqualTo(posOrderId)
    }

    @Test
    fun `orders updated more than 60 days ago publish zero jobs`() {
        enableFulfillmentSyncToFaire()
        val oldFulfillmentUpdatedAt = clock.currentInstant().minus(Duration.ofDays(61)).toString()
        shopifyClient.addOrder(
            ShopifyOrder(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1004L,
                        trackingCompany = "UPS",
                        trackingNumber = "1Z12345",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                        updatedAt = oldFulfillmentUpdatedAt,
                    ),
                ),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        runFulfillmentPusherJob(syncAll = false)

        assertThat(jobPublisher.publishedJobsCount<PushSingleFaireBrandOrderFulfillmentJob>()).isEqualTo(0)
    }

    @Test
    fun `syncAll true includes all-time orders with tracking number`() {
        enableFulfillmentSyncToFaire()
        val oldFulfillmentUpdatedAt = clock.currentInstant().minus(Duration.ofDays(61)).toString()
        val shopifyOrder = shopifyClient.addOrder(
            ShopifyOrder(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1005L,
                        trackingCompany = "UPS",
                        trackingNumber = "1Z12345",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                        updatedAt = oldFulfillmentUpdatedAt,
                    ),
                ),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        val posOrderId = transactor.callPrimaryReadOnly { session ->
            PosOrderQueries.findByExternalIdOrNull(session, brandsPosTester.posLinkId!!, shopifyOrder.id!!.toString())!!.id
        }

        runFulfillmentPusherJob(syncAll = true)

        val publishedJobs = jobPublisher.publishedJobs<PushSingleFaireBrandOrderFulfillmentJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().posOrderId).isEqualTo(posOrderId)
    }

    @Test
    fun `does not publish jobs when fulfillment sync to Faire not enabled`() {
        runFulfillmentPusherJob(syncAll = false)

        assertThat(jobPublisher.publishedJobsCount<PushSingleFaireBrandOrderFulfillmentJob>()).isEqualTo(0)
    }

    @Test
    fun `does not publish jobs when order sync disabled`() {
        transactor.callPrimary { session ->
            val brandLink =
                BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)
            brandLink?.updateFulfillmentSyncPreference(FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
        }
        brandsPosTester.togglePushOrderSetting(false)

        runFulfillmentPusherJob(syncAll = false)

        assertThat(jobPublisher.publishedJobsCount<PushSingleFaireBrandOrderFulfillmentJob>()).isEqualTo(0)
    }

    @Test
    fun `multiple fulfillments for same pos_order_id publish only one job`() {
        enableFulfillmentSyncToFaire()
        val shopifyOrder = shopifyClient.addOrder(
            ShopifyOrder(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1006L,
                        trackingCompany = "UPS",
                        trackingNumber = "1Z12345",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                    ShopifyFulfillment(
                        id = 1007L,
                        trackingCompany = "FedEx",
                        trackingNumber = "987654321",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        val posOrderId = transactor.callPrimaryReadOnly { session ->
            PosOrderQueries.findByExternalIdOrNull(session, brandsPosTester.posLinkId!!, shopifyOrder.id!!.toString())!!.id
        }

        runFulfillmentPusherJob(syncAll = false)

        val publishedJobs = jobPublisher.publishedJobs<PushSingleFaireBrandOrderFulfillmentJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().posOrderId).isEqualTo(posOrderId)
    }

    private fun enableFulfillmentSyncToFaire() {
        transactor.callPrimary { session ->
            val brandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)
            brandLink?.updateFulfillmentSyncPreference(FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
        }
    }

    private fun runFulfillmentPusherJob(syncAll: Boolean = false) {
        jobPublisher.clearAllJobs()
        jobPublisher.publish(
            FaireBrandFulfillmentPusherJob(
                identifierToken = brandsPosTester.brandToken,
                syncAll = syncAll,
            ),
        )
    }
}
