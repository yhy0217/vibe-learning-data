package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.encode.Gzip
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.SafeMetricLabel
import com.faire.metrics.UnsafeMetricLabel
import com.faire.metrics.datadog.ResultLabel
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyLineItem
import com.faire.proto.shopify.ShopifyOrder
import com.faire.shop_integration.kinesis.PosEntityEncodedJsonKinesisRecorder
import com.faire.shop_integration.kinesis.PosEntityEncodedJsonKinesisRecorder.Companion.PosEntity
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.shopify.TestShopifyQueryHelper
import com.faire.shop_integration.syncpos.shopify.TestShopifyWebhookHelper
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJob
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJobHandler
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosEntityKinesisJsonTestUtils
import com.faire.test.shop_integration.TestBrandsShopifyModule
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

private const val SHOPIFY_ORDER_UPDATE_METRIC_NAME = "SHOPIFY_ORDER_UPDATE"
private const val SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME = "com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookOrderUpdateJob"
private const val SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME = "com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJob"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class ShopifySalesChannelOrderWebhookTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var posEntityKinesisJsonTestUtils: PosEntityKinesisJsonTestUtils

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifyOrderPullerJobHandler: ShopifyOrderPullerJobHandler

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider:
        Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookHelper: TestShopifyWebhookHelper

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().completeIntegrationOnboarding().buildBrandTester()

        shopifyWebhookService.toggleWebhooks(enable = true)
    }

    @Test
    fun `update order by webhooks`() {
        val order = shopifyWebhookHelper.executeCodeAssertingWebhooks(
            posLinkToken = brandsPosTester.posLinkToken!!,
            expectedInventoryCountUpdateEvents = 0,
            expectedOrderUpdateJobs = 1,
        ) {
            val order = shopifyClient.createOrder(
                posCredentials = PosCredentials(
                    accessToken = brandsPosTester.posAccessToken,
                    merchantId = brandsPosTester.posMerchantId,
                ),
                order = ShopifyOrder(financialStatus = ShopifyOrder.FinancialStatus.authorized),
            ).order!!
            shopifyWebhookService.flushWebhookQueue()

            order
        }
        transactor.callPrimary { session ->
            val dbOrder = TestShopifyQueryHelper.getAllOrders(session).single()
            assertThat(dbOrder.external_id).isEqualTo(order.id.toString())

            with(posEntityKinesisJsonTestUtils.getRecordsForEntityType(PosEntity.POS_ORDER).last()) {
                assertThat(posEntityType).isEqualTo(PosEntityEncodedJsonKinesisRecorder.Companion.PosEntity.POS_ORDER.name)
                assertThat(posEntityId).isEqualTo(dbOrder.id.toString())
                assertThat(posLinkId).isEqualTo(dbOrder.pos_link.id.toString())
                assertThat(Gzip.decodeFromBase64String(encodedJson!!)).contains("\"financial_status\":\"authorized\"")
            }
        }
    }

    @Test
    fun `webhook update leads to stale data in orderPullerJob which fires failure metric`() {
        shopifyOrderPullerJobHandler.handle(ShopifyOrderPullerJob(brandsPosTester.posLinkToken!!))
        // pulling no data should not increment any metrics
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        clock.advance(1, TimeUnit.MINUTES)

        val order = shopifyClient.createOrder(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            order = createShopifyOrderWithItems(
                i = 1,
                numItems = 3,
            ),
        ).order!!
        // fire order.created webhook
        shopifyWebhookService.flushWebhookQueue()

        transactor.callPrimary { session ->
            val dbOrders = TestShopifyQueryHelper.getAllOrders(session)
            assertThat(dbOrders).hasSize(1)
            val dbOrder = dbOrders.single()
            assertThat(dbOrder.external_id).isEqualTo(order.id.toString())
        }
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME,
            successCount = 1,
            failureCount = 0,
        )
        shopifyOrderPullerJobHandler.handle(ShopifyOrderPullerJob(brandsPosTester.posLinkToken!!))

        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 1,
        )
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME,
            successCount = 1,
            failureCount = 0,
        )
    }

    @Test
    fun `order metrics fired have resource name attached`() {
        shopifyClient.createOrder(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            order = createShopifyOrderWithItems(
                i = 1,
                numItems = 3,
            ),
        )
        // fire order.created webhook
        shopifyWebhookService.flushWebhookQueue()

        assertThat(
            metricsClient.getLastMetricByTypeAndIdentifier(
                type = TypedMetric.MetricType.COUNTER,
                name = SHOPIFY_ORDER_UPDATE_METRIC_NAME,
            )!!.metric.dimensions,
        ).containsEntry("resource_name", SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME)
    }

    @Test
    fun `stale data in orderUpdated webhook handler fires failure metric`() {
        val orderPullJob = ShopifyOrderPullerJob(brandsPosTester.posLinkToken!!)
        shopifyOrderPullerJobHandler.handle(orderPullJob)
        // pulling no data should not increment any metrics
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        clock.advance(1, TimeUnit.MINUTES)

        val order = shopifyClient.createOrder(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            order = createShopifyOrderWithItems(
                i = 1,
                numItems = 3,
            ),
        ).order!!

        shopifyOrderPullerJobHandler.handle(ShopifyOrderPullerJob(brandsPosTester.posLinkToken!!))

        transactor.callPrimary { session ->
            val dbOrders = TestShopifyQueryHelper.getAllOrders(session)
            assertThat(dbOrders).hasSize(1)
            val dbOrder = dbOrders.single()
            assertThat(dbOrder.external_id).isEqualTo(order.id.toString())
        }
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 1,
            failureCount = 0,
        )
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        // fire order.created webhook
        shopifyWebhookService.flushWebhookQueue()

        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 1,
            failureCount = 0,
        )
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_WEBHOOK_ORDER_UPDATE_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 1,
        )
    }

    private fun assertOrderUpdateMetricCountForResourceIs(
        resourceName: String,
        successCount: Int,
        failureCount: Int,
    ) {
        assertThat(
            metricsClient.getCounterValueByIdentifier(
                name = SHOPIFY_ORDER_UPDATE_METRIC_NAME,
                dimensions = listOf(
                    SafeMetricLabel("result", ResultLabel.SUCCESS),
                    UnsafeMetricLabel("resource_name", resourceName),
                ),
            ),
        ).isEqualTo(successCount.toDouble())

        assertThat(
            metricsClient.getCounterValueByIdentifier(
                name = SHOPIFY_ORDER_UPDATE_METRIC_NAME,
                dimensions = listOf(
                    SafeMetricLabel("result", ResultLabel.FAILURE),
                    UnsafeMetricLabel("resource_name", resourceName),
                ),
            ),
        ).isEqualTo(failureCount.toDouble())
    }

    private fun createShopifyOrderWithItems(
        i: Int,
        numItems: Int,
        price: String? = null,
        createdAt: String? = null,
    ): ShopifyOrder {
        val lineItems = (1..numItems).map { index ->
            ShopifyLineItem(
                id = index.toLong(),
                price = i.toDouble() + index,
            )
        }
        return ShopifyOrder(
            totalPrice = price ?: lineItems.sumOf { it.price ?: 0.0 }.toString(),
            createdAt = createdAt ?: clock.currentInstant().toString(),
            updatedAt = createdAt ?: clock.currentInstant().toString(),
            lineItems = lineItems,
        )
    }
}
