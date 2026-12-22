package com.faire.shop_integration.syncpos.shopify.order

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.fromJson
import com.faire.core.encode.Gzip
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.UnsafeMetricLabel
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shopify.ShopifyFulfillment
import com.faire.proto.shopify.ShopifyLineItem
import com.faire.proto.shopify.ShopifyOrder
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106
import com.faire.shop_integration.PosOrderCancelReason
import com.faire.shop_integration.PosOrderFulfillmentStatus
import com.faire.shop_integration.RetailerPosTypeEnum
import com.faire.shop_integration.kinesis.PosEncodedJsonWithoutEntityKinesisRecorder.PosEncodedJsonWithoutEntityRecord
import com.faire.shop_integration.kinesis.PosEntityEncodedJsonKinesisRecorder.Companion.PosEntity.POS_ORDER
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.proto.PosEncodedJsonWithoutEntityRecord.UnencodedJsonType.POS_ORDER_LINE_ITEM
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIterator
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIteratorTestHelper
import com.faire.shop_integration.sync.timestamp_iterator.incremented
import com.faire.shop_integration.sync.timestamp_iterator.lagged
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.metrics.IntegrationSyncDelayMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderItem
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrderTable
import com.faire.shop_integration.syncpos.common.persistence.PosOrderFulfillmentQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventJob
import com.faire.shop_integration.syncpos.listener.PosSyncEventType.FULFILLMENT_UPDATED
import com.faire.shop_integration.syncpos.shopify.ShopifyFulfillmentStatus
import com.faire.shop_integration.util.toJavaInstant
import com.faire.shop_integration.util.toShopifyApiTimeString
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosEntityKinesisJsonTestUtils
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ObjectAssert
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME =
    "com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJob"
private const val SHOPIFY_ORDER_UPDATE_METRIC_NAME = "SHOPIFY_ORDER_UPDATE"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyOrderPullerJobHandlerTest {
    @MiskTestModule
    val module: Module = Modules.combine(
        Modules.override(
            TestBrandsShopifyModule(),
        ).with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("shopifyOrderPullerPageSize")
                fun shopifyOrderPullerPageSize(): Long = 1L
            },
        ),
        object : KAbstractModule() {
            override fun configure() {
                multibind<ShopifyOrderPullCompletedListener>().to<TestOrderPullCompletedListener>()
            }
        },
    )

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var timestampIteratorTestHelper: TimestampIteratorTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var posEntityKinesisJsonTestUtils: PosEntityKinesisJsonTestUtils

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var orderPullCompletedListener: TestOrderPullCompletedListener

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var linkedAt: Instant
    private lateinit var job: ShopifyOrderPullerJob

    @BeforeEach
    fun setup() {
        orderPullCompletedListener.completedPulls.clear()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        linkedAt = clock.currentInstant()
        job = ShopifyOrderPullerJob(brandsPosTester.posLinkToken!!)
        clock.advance(1, TimeUnit.DAYS)
    }

    @Test
    fun `correctly saves externalCreatedAt`() {
        val startTime = clock.currentInstant()
        clock.advance(1, TimeUnit.HOURS)

        val order = shopifyClient.addOrder(ShopifyOrder(createdAt = startTime.toString()))
        assertDbPosOrderCountIs(0)
        val updatedTime = clock.currentInstant()
        clock.advance(Duration.ofHours(3))
        jobPublisher.publish(job)
        MetricAssert.assertThatMetric(IntegrationSyncDelayMetric)
            .withLabels(
                IntegrationSyncDelayMetric.Labels.DATA_STREAM withValue SynchronizationMetric.DataStream.ORDER,
                IntegrationSyncDelayMetric.Labels.INTEGRATION_TYPE withValue RetailerPosTypeEnum.RetailerPosType.SHOPIFY,
            )
            .hasMinValueOf(Duration.ofHours(3).toMillis())
        val record = posEntityKinesisJsonTestUtils.getRecordsForEntityType(POS_ORDER)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            with(dbOrder) {
                assertThat(externalCreatedAt).isEqualTo(startTime)
                assertThat(external_updated_at).isEqualTo(updatedTime)
            }

            with(record.first()) {
                assertThat(posEntityType).isEqualTo(POS_ORDER.name)
                assertThat(posEntityId).isEqualTo(dbOrder.id.toString())
                assertThat(posLinkId).isEqualTo(brandsPosTester.posLinkId.toString())
                val jsonPayload = JsonParser.parseString(gson.toJson(order)).asJsonObject
                assertThat(jsonPayload.remove("line_items")).isNotNull()
                assertThat(Gzip.decodeFromBase64String(encodedJson!!)).isEqualTo(gson.toJson(jsonPayload))
            }
        }
    }

    @Test
    fun `pulling orders write line items on Kinesis`() {
        val insertInstant = clock.currentInstant()
        val shopifyLineItem1 = ShopifyLineItem(id = 1604, quantity = 2)
        val shopifyLineItem2 = ShopifyLineItem(id = 1605)
        val shopifyOrder = shopifyClient.addOrder(ShopifyOrder(lineItems = listOf(shopifyLineItem1, shopifyLineItem2)))
        assertDbPosOrderCountIs(0)
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        // Line items are created and written in the Kinesis
        val records = posEntityKinesisJsonTestUtils.getRecordsWithoutEntity(POS_ORDER_LINE_ITEM)
        assertThat(records).hasSize(2)
        val recordLineItem1 = records.single { it.externalId == "1604" }
        assertLineItemKinesisRecord(recordLineItem1, shopifyLineItem1, insertInstant)
        val recordLineItem2 = records.single { it.externalId == "1605" }
        assertLineItemKinesisRecord(recordLineItem2, shopifyLineItem2, insertInstant)

        // Line items are updated and written in the Kinesis
        clock.advance(1, TimeUnit.DAYS)
        val updateInstant = clock.currentInstant()
        val updatedShopifyLineItem1 = shopifyLineItem1.copy(quantity = 5)
        shopifyClient.updateOrder(
            shopifyOrder.copy(
                lineItems = listOf(updatedShopifyLineItem1, shopifyLineItem2),
                updatedAt = clock.currentInstant().toString(),
            ),
        )
        jobPublisher.publish(job)
        val updatedRecords = posEntityKinesisJsonTestUtils.getRecordsWithoutEntity(POS_ORDER_LINE_ITEM)
        assertThat(updatedRecords).hasSize(4)
        val updatedRecordLineItem1 = updatedRecords.single { it.externalId == "1604" && it.createdAt != insertInstant }
        assertLineItemKinesisRecord(updatedRecordLineItem1, updatedShopifyLineItem1, updateInstant)
        val updatedRecordLineItem2 = updatedRecords.single { it.externalId == "1605" && it.createdAt != insertInstant }
        assertLineItemKinesisRecord(updatedRecordLineItem2, shopifyLineItem2, updateInstant)
    }

    @Test
    fun `timestamp iterator still has set_at if nothing is found the first time the job is run`() {
        // no timestamp iterator
        assertThat(getTimestampIterator()).isNull()

        // job should create iterator even if there is no data
        val jobRunTime = clock.currentInstant()
        jobPublisher.publish(job)

        // no orders we pulled
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbPosOrderTable).list().size
            },
        ).isEqualTo(0)

        // we still assigned the setAt time
        with(getTimestampIterator()!!) {
            assertThat(nextMinTime).isNull()
            assertThat(setAt).isEqualTo(jobRunTime)
        }
    }

    @Test
    fun `timestamp iterator is moved forward by min increment if max updated at on orders is less than min step`() {
        val startTime = clock.currentDateTime()
        val startTimeMinusLagInterval = startTime.lagged()

        // create an order at the start time
        shopifyClient.createOrder(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            order = ShopifyOrder(),
        )
        jobPublisher.publish(job)

        with(getTimestampIterator()!!) {
            assertThat(setAt).isEqualTo(startTime.toJavaInstant())
            assertThat(nextMinTime).isEqualTo(startTimeMinusLagInterval.toJavaInstant())
        }

        // simulate replication lag on shopify and getting an order in the past
        clock.setNow(startTimeMinusLagInterval)
        shopifyClient.createOrder(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            order = ShopifyOrder(),
        )

        // back to the future
        clock.advance(1, TimeUnit.DAYS)
        val run2Time = clock.currentInstant()
        jobPublisher.publish(job)

        val expectedNextMinTime = startTimeMinusLagInterval.incremented()
        with(getTimestampIterator()!!) {
            assertThat(nextMinTime).isEqualTo(expectedNextMinTime.toJavaInstant())
            assertThat(setAt).isEqualTo(run2Time)
        }
    }

    @Test
    fun `can sync orders from the past with syncAll=true`() {
        // move time forward so orders are all after linking time
        clock.advance(1000, TimeUnit.DAYS)
        val initialSyncTime = clock.currentDateTime()

        // create an order in the present
        shopifyClient.addOrder()
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(initialSyncTime.lagged().toJavaInstant())

        // create an order in the past and demonstrate it isn't pulled
        val aWeekAgo = initialSyncTime.minusDays(7)
        clock.setNow(aWeekAgo)
        shopifyClient.addOrder()
        clock.setNow(initialSyncTime) // reset time

        // no order pulled in by regular job
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(
            initialSyncTime.lagged().incremented().toJavaInstant(),
        )

        // older order is pulled in with syncAll = true
        val syncAllJob = ShopifyOrderPullerJob(identifierToken = brandsPosTester.posLinkToken!!, syncAll = true)
        jobPublisher.publish(syncAllJob)
        assertDbPosOrderCountIs(2)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(
            initialSyncTime.lagged().incremented().incremented().toJavaInstant(),
        )
    }

    @Test
    fun `can't pull ancient orders even when syncing all`() {
        clock.advance(Duration.ofDays(1))
        shopifyClient.addOrder()

        clock.advance(Duration.ofDays(100))
        jobPublisher.publish(ShopifyOrderPullerJob(identifierToken = brandsPosTester.posLinkToken!!, syncAll = true))

        // It's been a long time since the order was created.
        // Even though it's newer than the pos link, we don't expect to be able to find orders from that long ago.
        assertDbPosOrderCountIs(0)
    }

    @Test
    fun `can't pull orders older than pos link even when syncing all`() {
        clock.setNow(DateTime(linkedAt.toEpochMilli()).minusDays(2))
        shopifyClient.addOrder()

        clock.advance(Duration.ofDays(4))
        jobPublisher.publish(ShopifyOrderPullerJob(identifierToken = brandsPosTester.posLinkToken!!, syncAll = true))

        assertDbPosOrderCountIs(0)
    }

    @Test
    fun `uses paging for order retrieval`() {
        assertDbPosOrderCountIs(0)

        shopifyClient.addOrder()
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        clock.advance(1, TimeUnit.DAYS)
        shopifyClient.addOrder()
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(2)

        clock.advance(1, TimeUnit.DAYS)
        // need to add two here because first order will be cut off by minimum update time
        shopifyClient.addOrder()
        shopifyClient.addOrder()
        shopifyClient.failOnPage = 3
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(3)
    }

    @Test
    fun `successful pull fires success metric`() {
        jobPublisher.publish(job)
        // pulling no data should not increment any metrics
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        shopifyClient.addOrder()
        shopifyClient.addOrder()
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(2)
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 2,
            failureCount = 0,
        )
    }

    @Test
    fun `metric has job name attached`() {
        jobPublisher.publish(job)
        // pulling no data should not increment any metrics
        assertOrderUpdateMetricCountForResourceIs(
            SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME,
            successCount = 0,
            failureCount = 0,
        )
        shopifyClient.addOrder()
        jobPublisher.publish(job)
        assertThat(
            metricsClient.getLastMetricByTypeAndIdentifier(
                type = TypedMetric.MetricType.COUNTER,
                name = SHOPIFY_ORDER_UPDATE_METRIC_NAME,
            )!!.metric.dimensions,
        ).containsEntry("resource_name", SHOPIFY_ORDER_PULLER_JOB_RESOURCE_NAME)
    }

    @ParameterizedTest
    @MethodSource("persistCancelReasonTestCases")
    fun `persist cancelled at and cancel reason`(
        shopifyOrderCancelReason: ShopifyOrder.CancelReason,
        posOrderCancelReason: PosOrderCancelReason,
    ) {
        shopifyClient.addOrder(
            ShopifyOrder(
                cancelledAt = clock.currentInstant().toString(),
                cancelReason = shopifyOrderCancelReason,
            ),
        )

        assertDbPosOrderCountIs(0)

        jobPublisher.publish(job)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            with(dbOrder) {
                assertThat(cancelledAt).isEqualTo(clock.currentInstant().toShopifyApiTimeString())
                assertThat(cancelReason).isEqualTo(posOrderCancelReason)
            }
        }
    }

    @Test
    fun `pulling orders writes line items to DB`() {
        val shopifyLineItem1 = ShopifyLineItem(
            id = 1604,
            quantity = 3L,
            title = "Test Item 1",
            variantId = 567L,
            variantTitle = "Product Variation Name",
        )
        val shopifyLineItem2 = ShopifyLineItem(
            id = 1605,
            quantity = 5L,
            title = "Test Item 2",
            variantId = 918L,
            variantTitle = "Product Variation Name",
        )
        val shopifyLineItems = listOf(shopifyLineItem1, shopifyLineItem2)
        val shopifyOrder = shopifyClient.addOrder(ShopifyOrder(lineItems = shopifyLineItems))
        assertDbPosOrderCountIs(0)
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            assertThat(dbOrder.items).hasSize(2)
            for (lineItem in shopifyLineItems) {
                val dbOrderItem = dbOrder.items.single { it.external_id == lineItem.id!!.toString() }
                assertThat(dbOrderItem).isEqualToShopifyLineItemWithData(
                    session = session,
                    lineItem = lineItem,
                    shopifyOrder = shopifyOrder,
                    dbOrder = dbOrder,
                )
            }
        }

        clock.advance(1, TimeUnit.DAYS)
        val shopifyLineItem3 = shopifyLineItem2.copy(id = 1606)
        val updatedOrder = shopifyClient.updateOrder(
            order = shopifyOrder.copy(
                lineItems = listOf(shopifyLineItem1, shopifyLineItem3),
                updatedAt = clock.currentInstant().toString(),
            ),
        )
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            assertThat(dbOrder.items).hasSize(3)
            for (lineItem in shopifyLineItems + listOf(shopifyLineItem3)) {
                val dbOrderItem = dbOrder.items.single { it.external_id == lineItem.id!!.toString() }
                assertThat(dbOrderItem).isEqualToShopifyLineItemWithData(
                    session = session,
                    lineItem = lineItem,
                    shopifyOrder = updatedOrder,
                    dbOrder = dbOrder,
                    deleted = lineItem.id == shopifyLineItem2.id,
                )
            }
        }
    }

    private fun ObjectAssert<DbPosOrderItem?>.isEqualToShopifyLineItemWithData(
        session: ReadSession,
        lineItem: ShopifyLineItem,
        shopifyOrder: ShopifyOrder,
        dbOrder: DbPosOrder,
        deleted: Boolean = false,
    ) {
        satisfies { actual ->
            with(actual!!) {
                assertThat(product_name).isEqualTo(lineItem.title)
                assertThat(pos_product_option_external_id).isEqualTo(lineItem.variantId?.toString())
                assertThat(variation_name).isEqualTo(lineItem.variantTitle)
                assertThat(quantity).isEqualTo(lineItem.quantity?.toDouble())

                assertThat(pos_link_id).isEqualTo(brandsPosTester.posLinkId)
                assertThat(order).isEqualTo(dbOrder)
                assertThat(external_id).isEqualTo(lineItem.id.toString())
                assertThat(external_updated_at).isEqualTo(Instant.parse(shopifyOrder.updatedAt!!))

                assertThat(uid).isNull()
                assertThat(note).isNull()
                assertThat(total_amount_cents).isNull()
                assertThat(base_price_money_amount).isNull()
                assertThat(gross_sales_money_amount).isNull()
                assertThat(total_discount_money_amount).isNull()
                assertThat(total_tax_money_amount).isNull()
                assertThat(currency).isNull()
                assertThat(base_sale_amount).isNull()
                assertThat(this.deleted).isEqualTo(deleted)
            }
        }
    }

    private fun getTimestampIterator(): TimestampIterator? {
        return timestampIteratorTestHelper.getTimestampIterator(job, ShopifyOrderPullerConfig.uniqueIdentifierName)
    }

    private fun getAllOrders(session: ReadSession): List<DbPosOrder> {
        return session.createYawnCriteria(DbPosOrderTable).list()
    }

    private fun assertDbPosOrderCountIs(count: Long) {
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbPosOrderTable).rowCount()
            },
        ).isEqualTo(count)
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
                    UnsafeMetricLabel("result", "success"),
                    UnsafeMetricLabel("resource_name", resourceName),
                ),
            ),
        ).isEqualTo(successCount.toDouble())

        assertThat(
            metricsClient.getCounterValueByIdentifier(
                name = SHOPIFY_ORDER_UPDATE_METRIC_NAME,
                dimensions = listOf(
                    UnsafeMetricLabel("result", "failure"),
                    UnsafeMetricLabel("resource_name", resourceName),
                ),
            ),
        ).isEqualTo(failureCount.toDouble())
    }

    private fun assertLineItemKinesisRecord(
        kinesisRecord: PosEncodedJsonWithoutEntityRecord,
        expectedShopifyLineItem: ShopifyLineItem,
        expectedCreatedAt: Instant,
    ) {
        val actualShopifyLineItem = gson.fromJson<ShopifyLineItem>(
            Gzip.decodeFromBase64String(kinesisRecord.encodedJson!!),
        )
        assertThat(actualShopifyLineItem).isEqualTo(expectedShopifyLineItem)
        assertThat(kinesisRecord.createdAt).isEqualTo(expectedCreatedAt)
    }

    @Test
    fun `correctly persists fulfillments when order is created`() {
        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5001L,
                createShopifyFulfillment(id = 1001L, trackingNumber = "1234567890"),
                createShopifyFulfillment(id = 1002L, trackingCompany = "FedEx", trackingNumber = "9876543210"),
                createShopifyFulfillment(id = 1003L, trackingNumber = "3333333333", status = ShopifyFulfillmentStatus.CANCELLED.value),
            ),
        )

        assertDbPosOrderCountIs(0)
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)

            assertThat(fulfillments).hasSize(3)
            val dbFulfillment1 = fulfillments.single { it.external_id == "1001" }
            assertThat(dbFulfillment1.trackingCompany).isEqualTo("USPS")
            assertThat(dbFulfillment1.trackingNumber).isEqualTo("1234567890")
            assertThat(dbFulfillment1.status).isEqualTo(PosOrderFulfillmentStatus.SUCCESS)

            val dbFulfillment2 = fulfillments.single { it.external_id == "1002" }
            assertThat(dbFulfillment2.trackingCompany).isEqualTo("FedEx")
            assertThat(dbFulfillment2.trackingNumber).isEqualTo("9876543210")
            assertThat(dbFulfillment2.status).isEqualTo(PosOrderFulfillmentStatus.SUCCESS)

            val dbFulfillment3 = fulfillments.single { it.external_id == "1003" }
            assertThat(dbFulfillment3.status).isEqualTo(PosOrderFulfillmentStatus.CANCELLED)
        }
    }

    @Test
    fun `correctly persists fulfillment with open status`() {
        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5003L,
                createShopifyFulfillment(
                    id = 1004L,
                    trackingNumber = "4444444444",
                    status = ShopifyFulfillmentStatus.OPEN.value,
                ),
            ),
        )

        assertDbPosOrderCountIs(0)
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)
            assertThat(fulfillments).hasSize(1)
            assertThat(fulfillments.single().external_id).isEqualTo("1004")
            assertThat(fulfillments.single().status).isEqualTo(PosOrderFulfillmentStatus.OPEN)
        }
    }

    @Test
    fun `correctly updates fulfillments when order is updated`() {
        val order = shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5002L,
                createShopifyFulfillment(id = 2001L, trackingNumber = "1111111111"),
            ),
        )

        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        // Update order with new fulfillments (upsert pattern: update existing, create new)
        val updatedFulfillment1 = createShopifyFulfillment(
            id = 2001L,
            trackingNumber = "2222222222", // Updated tracking number
        )
        val newFulfillment2 = createShopifyFulfillment(
            id = 2002L,
            trackingCompany = "DHL",
            trackingNumber = "3333333333",
        )
        // Advance clock first to ensure the updated order has a newer timestamp than the original
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            order.copy(
                fulfillments = listOf(updatedFulfillment1, newFulfillment2),
                updatedAt = clock.currentInstant().toString(),
            ),
        )

        jobPublisher.publish(job)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)

            // Should have 2 fulfillments (updated existing, created new)
            assertThat(fulfillments).hasSize(2)

            val dbFulfillment1 = fulfillments.single { it.external_id == "2001" }
            assertThat(dbFulfillment1.trackingCompany).isEqualTo("USPS")
            assertThat(dbFulfillment1.trackingNumber).isEqualTo("2222222222") // Updated value
            assertThat(dbFulfillment1.status).isEqualTo(PosOrderFulfillmentStatus.SUCCESS)

            val dbFulfillment2 = fulfillments.single { it.external_id == "2002" }
            assertThat(dbFulfillment2.trackingCompany).isEqualTo("DHL")
            assertThat(dbFulfillment2.trackingNumber).isEqualTo("3333333333")
            assertThat(dbFulfillment2.status).isEqualTo(PosOrderFulfillmentStatus.SUCCESS)
        }

        // Test deletion: remove fulfillment2, keeping only fulfillment1
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            order.copy(
                fulfillments = listOf(updatedFulfillment1),
                updatedAt = clock.currentInstant().toString(),
            ),
        )

        jobPublisher.publish(job)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)

            // Should have 1 fulfillment (fulfillment2 was deleted)
            assertThat(fulfillments).hasSize(1)

            val dbFulfillment1 = fulfillments.single { it.external_id == "2001" }
            assertThat(dbFulfillment1.trackingCompany).isEqualTo("USPS")
            assertThat(dbFulfillment1.trackingNumber).isEqualTo("2222222222")
            assertThat(dbFulfillment1.status).isEqualTo(PosOrderFulfillmentStatus.SUCCESS)
        }
    }

    @Test
    fun `correctly persists trackingNumbers list when fulfillment has trackingNumbers`() {
        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5010L,
                createShopifyFulfillment(
                    id = 1010L,
                    trackingNumber = "1",
                    trackingNumbers = listOf("1", "2"),
                ),
            ),
        )

        assertDbPosOrderCountIs(0)
        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)
            assertThat(fulfillments).hasSize(1)
            val dbFulfillment = fulfillments.single()
            assertThat(dbFulfillment.external_id).isEqualTo("1010")
            assertThat(dbFulfillment.trackingNumber).isEqualTo("1")
            assertThat(dbFulfillment.trackingNumbers).containsExactly("1", "2")
        }
    }

    @Test
    fun `update fulfillment with new trackingNumbers list updates DB`() {
        val order = shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5011L,
                createShopifyFulfillment(
                    id = 2011L,
                    trackingNumber = "A",
                    trackingNumbers = listOf("A"),
                ),
            ),
        )

        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        val updatedFulfillment = createShopifyFulfillment(
            id = 2011L,
            trackingNumber = "A",
            trackingNumbers = listOf("A", "B"),
        )
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            order.copy(
                fulfillments = listOf(updatedFulfillment),
                updatedAt = clock.currentInstant().toString(),
            ),
        )

        jobPublisher.publish(job)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)
            assertThat(fulfillments).hasSize(1)
            val dbFulfillment = fulfillments.single()
            assertThat(dbFulfillment.external_id).isEqualTo("2011")
            assertThat(dbFulfillment.trackingNumbers).containsExactly("A", "B")
        }
    }

    @Test
    fun `correctly handles order with no fulfillments`() {
        shopifyClient.addOrder(
            ShopifyOrder(
                id = 5003L,
                fulfillments = listOf(),
            ),
        )

        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)
            assertThat(fulfillments).isEmpty()
        }
    }

    @Test
    fun `skips fulfillment without ID`() {
        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5004L,
                createShopifyFulfillment(id = 3001L, trackingNumber = "4444444444"),
                ShopifyFulfillment(
                    id = null,
                    trackingCompany = "FedEx",
                    trackingNumber = "5555555555",
                    status = ShopifyFulfillmentStatus.SUCCESS.value,
                ),
            ),
        )

        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val fulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)

            // Should only have the fulfillment with ID
            assertThat(fulfillments).hasSize(1)
            assertThat(fulfillments.single().external_id).isEqualTo("3001")
            assertThat(fulfillments.single().status).isEqualTo(PosOrderFulfillmentStatus.SUCCESS)
        }
    }

    @Test
    fun `truncates long tracking company and tracking number to max length`() {
        val longTrackingCompany = "a".repeat(300)
        val longTrackingNumber = "b".repeat(300)

        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5005L,
                createShopifyFulfillment(
                    id = 4001L,
                    trackingCompany = longTrackingCompany,
                    trackingNumber = longTrackingNumber,
                ),
            ),
        )

        jobPublisher.publish(job)
        assertDbPosOrderCountIs(1)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = getAllOrders(session).single()
            val dbFulfillments = PosOrderFulfillmentQueries.findByPosOrderId(session, dbOrder.pos_link_id, dbOrder.id)

            assertThat(dbFulfillments).hasSize(1)
            val fulfillment = dbFulfillments.single()
            assertThat(fulfillment.trackingCompany).hasSize(255)
            assertThat(fulfillment.trackingCompany).isEqualTo("a".repeat(255))
            assertThat(fulfillment.trackingNumber).hasSize(255)
            assertThat(fulfillment.trackingNumber).isEqualTo("b".repeat(255))
            assertThat(fulfillment.status).isEqualTo(PosOrderFulfillmentStatus.SUCCESS)
        }
    }

    private fun enableIntegrationToFaireFulfillmentSync() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            dbBrandLink.enableShopifyFulfillmentSync()
            session.update(dbBrandLink)
        }
    }

    @Test
    fun `publishes FULFILLMENT_UPDATED event when fulfillments are added`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        enableIntegrationToFaireFulfillmentSync()

        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5007L,
                createShopifyFulfillment(id = 7001L, trackingNumber = "1111111111"),
            ),
        )

        jobPublisher.publish(job)

        assertFulfillmentUpdatedEventPublished(expectedPosLinkToken = brandsPosTester.posLinkToken)
    }

    @Test
    fun `publishes FULFILLMENT_UPDATED event when fulfillment tracking info is updated`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        enableIntegrationToFaireFulfillmentSync()

        val order = shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5008L,
                createShopifyFulfillment(id = 7002L, trackingNumber = "2222222222"),
            ),
        )

        jobPublisher.publish(job)
        jobPublisher.takePublishedJobs<PosSyncEventJob>() // Clear initial event

        // Update fulfillment with new tracking info
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            order.copy(
                fulfillments = listOf(
                    createShopifyFulfillment(
                        id = 7002L,
                        trackingCompany = "FedEx", // Changed
                        trackingNumber = "3333333333", // Changed
                    ),
                ),
                updatedAt = clock.currentInstant().toString(),
            ),
        )

        jobPublisher.publish(job)

        assertFulfillmentUpdatedEventPublished()
    }

    @Test
    fun `publishes FULFILLMENT_UPDATED event when fulfillment is removed`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        enableIntegrationToFaireFulfillmentSync()

        val order = shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5009L,
                createShopifyFulfillment(id = 7003L, trackingNumber = "4444444444"),
            ),
        )

        jobPublisher.publish(job)
        jobPublisher.takePublishedJobs<PosSyncEventJob>() // Clear initial event

        // Remove fulfillment
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            order.copy(
                fulfillments = listOf(), // Removed
                updatedAt = clock.currentInstant().toString(),
            ),
        )

        jobPublisher.publish(job)

        // Verify PosSyncEventJob was published
        val publishedEvents = jobPublisher.takePublishedJobs<PosSyncEventJob>()
            .filter { it.posSyncEvent.eventType == FULFILLMENT_UPDATED }
        assertThat(publishedEvents).hasSize(1)
        val event = publishedEvents.single().posSyncEvent
        assertThat(event.posOrderId).isNotNull()
    }

    @Test
    fun `does not publish FULFILLMENT_UPDATED event when fulfillments do not change`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        enableIntegrationToFaireFulfillmentSync()

        val fulfillment = createShopifyFulfillment(id = 7004L, trackingNumber = "5555555555")
        val order = shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5010L,
                fulfillment,
            ),
        )

        jobPublisher.publish(job)
        jobPublisher.takePublishedJobs<PosSyncEventJob>() // Clear initial event

        // Update order with same fulfillments (no changes)
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            order.copy(
                fulfillments = listOf(fulfillment), // Same fulfillment
                updatedAt = clock.currentInstant().toString(),
            ),
        )

        jobPublisher.publish(job)

        assertNoFulfillmentUpdatedEventPublished()
    }

    @Test
    fun `does not publish FULFILLMENT_UPDATED event when sync is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, false)
        enableIntegrationToFaireFulfillmentSync()

        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5011L,
                createShopifyFulfillment(id = 7005L, trackingNumber = "6666666666"),
            ),
        )

        jobPublisher.publish(job)

        assertNoFulfillmentUpdatedEventPublished()
    }

    @Test
    fun `does not publish FULFILLMENT_UPDATED event when sync preference does not allow integration-to-faire`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106, true)
        // Don't enable integration-to-faire sync

        shopifyClient.addOrder(
            createShopifyOrderWithFulfillments(
                orderId = 5012L,
                createShopifyFulfillment(id = 7006L, trackingNumber = "7777777777"),
            ),
        )

        jobPublisher.publish(job)

        assertNoFulfillmentUpdatedEventPublished()
    }

    private fun createShopifyFulfillment(
        id: Long,
        trackingCompany: String = "USPS",
        trackingNumber: String,
        trackingNumbers: List<String>? = null,
        status: String = ShopifyFulfillmentStatus.SUCCESS.value,
    ): ShopifyFulfillment {
        return ShopifyFulfillment(
            id = id,
            trackingCompany = trackingCompany,
            trackingNumber = trackingNumber,
            trackingNumbers = trackingNumbers ?: listOf(),
            status = status,
        )
    }

    private fun createShopifyOrderWithFulfillments(
        orderId: Long,
        vararg fulfillments: ShopifyFulfillment,
    ): ShopifyOrder {
        return ShopifyOrder(
            id = orderId,
            fulfillments = fulfillments.toList(),
        )
    }

    @Test
    fun `order pull completion is announced once per pull, not once per pulled order`() {
        shopifyClient.addOrder(ShopifyOrder(id = 1L))
        shopifyClient.addOrder(ShopifyOrder(id = 2L))
        val pullCompletedAt = clock.currentInstant()

        jobPublisher.publish(job)

        assertDbPosOrderCountIs(2)
        assertThat(orderPullCompletedListener.completedPulls)
            .containsExactly(brandsPosTester.posLinkId!! to pullCompletedAt)
    }

    private fun assertFulfillmentUpdatedEventPublished(
        expectedPosLinkToken: Token<RETAILER_POS_LINK>? = null,
    ) {
        val publishedEvents = jobPublisher.takePublishedJobs<PosSyncEventJob>()
            .filter { it.posSyncEvent.eventType == FULFILLMENT_UPDATED }
        assertThat(publishedEvents).hasSize(1)
        val event = publishedEvents.single().posSyncEvent
        if (expectedPosLinkToken != null) {
            assertThat(event.posLinkToken).isEqualTo(expectedPosLinkToken)
        }
        assertThat(event.posOrderId).isNotNull()
    }

    private fun assertNoFulfillmentUpdatedEventPublished() {
        val publishedEvents = jobPublisher.takePublishedJobs<PosSyncEventJob>()
            .filter { it.posSyncEvent.eventType == FULFILLMENT_UPDATED }
        assertThat(publishedEvents).isEmpty()
    }

    @Singleton
    internal class TestOrderPullCompletedListener @Inject constructor() : ShopifyOrderPullCompletedListener {
        val completedPulls = mutableListOf<Pair<Id<DbPosLink>, Instant>>()

        override fun onOrderPullCompleted(posLinkId: Id<DbPosLink>, completedAt: Instant) {
            completedPulls += posLinkId to completedAt
        }
    }

    companion object {
        @JvmStatic
        fun persistCancelReasonTestCases(): List<Arguments> {
            return listOf(
                Arguments.of(ShopifyOrder.CancelReason.customer, PosOrderCancelReason.CUSTOMER),
                Arguments.of(ShopifyOrder.CancelReason.fraud, PosOrderCancelReason.FRAUD),
                Arguments.of(ShopifyOrder.CancelReason.inventory, PosOrderCancelReason.INVENTORY),
                Arguments.of(ShopifyOrder.CancelReason.declined, PosOrderCancelReason.DECLINED),
                Arguments.of(ShopifyOrder.CancelReason.staff, PosOrderCancelReason.STAFF),
                Arguments.of(ShopifyOrder.CancelReason.other, PosOrderCancelReason.OTHER),
            )
        }
    }
}
