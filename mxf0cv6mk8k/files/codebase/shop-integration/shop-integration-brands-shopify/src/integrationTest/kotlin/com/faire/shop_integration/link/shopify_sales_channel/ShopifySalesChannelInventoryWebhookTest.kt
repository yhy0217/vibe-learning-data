package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.core.encode.Gzip
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyInventoryLevel
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.kinesis.PosEntityEncodedJsonKinesisRecorder
import com.faire.shop_integration.kinesis.PosEntityEncodedJsonKinesisRecorder.Companion.PosEntity
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.shopify.TestShopifyWebhookHelper
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.util.toShopifyApiTimeString
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosEntityKinesisJsonTestUtils
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.TestPosSyncEventListener
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyInventoryService
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.properties.Delegates

private const val SHOPIFY_INVENTORY_UPDATE_METRIC_NAME = "SHOPIFY_INVENTORY_UPDATE"
private const val SHOPIFY_WEBHOOK_INVENTORY_UPDATE_JOB_RESOURCE_NAME = "com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookInventoryLevelUpdateJob"

/**
 * Covers the real webhook ingress: signature handling, routing an inbound Shopify webhook to the right job, and
 * the resulting side effects (DB writes, events, metrics, kinesis records). The inventory-update job handler's own
 * decision logic (outdated updates, unknown location, unmatched product option) is covered more cheaply by
 * [com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookInventoryLevelUpdateJobHandlerTest].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class ShopifySalesChannelInventoryWebhookTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var posEntityKinesisJsonTestUtils: PosEntityKinesisJsonTestUtils

    @Inject
    private lateinit var posSyncEventListener: TestPosSyncEventListener

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider:
        Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookHelper: TestShopifyWebhookHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyInventoryService: FakeShopifyInventoryService

    private lateinit var brandsPosTester: BrandsPosTester
    private var shopifyLocationId by Delegates.notNull<Long>()

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().completeIntegrationOnboarding().buildBrandTester()

        shopifyWebhookService.toggleWebhooks(enable = true)
        shopifyLocationId = brandsPosTester.getPosLocations().locations.single().id!!.toLong()
    }

    @Test
    fun `update inventory level by webhooks`() {
        val shopifyProduct = shopifyClient.addProduct()
        pullShopifyLocationAndProducts()
        flushWebhookQueueAndClearUpEvents()
        clock.advance(2, TimeUnit.HOURS)

        shopifyWebhookHelper.executeCodeAssertingWebhooks(
            posLinkToken = brandsPosTester.posLinkToken!!,
            expectedInventoryUpdateJobs = 1,
            expectedInventoryCountUpdateEvents = 1,
        ) {
            val inventoryLevel = shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyProduct.variants[0].inventoryItemId!!,
                available = 10,
                locationId = shopifyLocationId,
            ).inventory_level!!
            shopifyWebhookService.flushWebhookQueue()

            inventoryLevel
        }
        transactor.callPrimary { session ->
            val externalId = shopifyProduct.variants[0].id.toString()
            with(
                InventoryCountQueries.singleOrNullByPosProductOptionExternalId(
                    session,
                    brandsPosTester.posLinkId!!,
                    externalId,
                )!!,
            ) {
                assertThat(location_id).isEqualTo(shopifyLocationId.toString())
                assertThat(quantity).isEqualTo(10)
            }
        }
    }

    @Test
    fun `inventory count will be deleted with a disconnect event`() {
        val shopifyProduct = shopifyClient.addProduct()
        pullShopifyLocationAndProducts()
        flushWebhookQueueAndClearUpEvents()
        clock.advance(2, TimeUnit.HOURS)

        val inventoryLevel = shopifyWebhookHelper.executeCodeAssertingWebhooks(
            posLinkToken = brandsPosTester.posLinkToken!!,
            expectedInventoryUpdateJobs = 1,
            expectedInventoryCountUpdateEvents = 1,
        ) {
            val inventoryLevel = shopifyClient.setInventoryLevel(
                inventoryItemId = shopifyProduct.variants[0].inventoryItemId!!,
                available = 10,
                locationId = shopifyLocationId,
            ).inventory_level!!
            shopifyWebhookService.flushWebhookQueue()

            inventoryLevel
        }
        transactor.callPrimary { session ->
            val externalId = shopifyProduct.variants[0].id.toString()
            with(
                InventoryCountQueries.singleOrNullByPosProductOptionExternalId(
                    session,
                    brandsPosTester.posLinkId!!,
                    externalId,
                )!!,
            ) {
                assertThat(location_id).isEqualTo(shopifyLocationId.toString())
                assertThat(quantity).isEqualTo(10)
            }
        }
        flushWebhookQueueAndClearUpEvents()

        shopifyWebhookHelper.fireInventoryDisconnectWebhookEvent(
            posLinkToken = brandsPosTester.posLinkToken!!,
            merchantId = brandsPosTester.posMerchantId,
            event = inventoryLevel,
            app = SHOPIFY_SALES_CHANNEL_APP,
        )

        transactor.callPrimary { session ->
            val externalId = shopifyProduct.variants[0].id.toString()
            with(
                InventoryCountQueries.singleOrNullByPosProductOptionExternalId(
                    session,
                    brandsPosTester.posLinkId!!,
                    externalId,
                )!!,
            ) {
                assertThat(location_id).isEqualTo(shopifyLocationId.toString())
                assertThat(quantity).isNull()
                assertThat(deleted).isTrue()
                assertThat(external_updated_at).isNull()
            }
        }
    }

    @Test
    fun `when Shopify product doesn't exist, no inventory events are triggered by webhooks`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210, false)
        val shopifyProduct = shopifyClient.addProduct()
        flushWebhookQueueAndClearUpEvents()
        val inventoryItemId = shopifyProduct.variants.single().inventoryItemId
        clock.advance(2, TimeUnit.HOURS)

        val inventoryLevel = ShopifyInventoryLevel(
            available = 10L,
            inventoryItemId = inventoryItemId,
            locationId = shopifyLocationId,
            updatedAt = clock.currentInstant().toShopifyApiTimeString(),
        )
        shopifyWebhookHelper.fireInventoryUpdateWebhookEvent(
            posLinkToken = brandsPosTester.posLinkToken!!,
            merchantId = brandsPosTester.posMerchantId,
            event = inventoryLevel,
            expectedEventCount = 0,
            app = SHOPIFY_SALES_CHANNEL_APP,
        )

        shopifyWebhookHelper.fireInventoryDisconnectWebhookEvent(
            posLinkToken = brandsPosTester.posLinkToken!!,
            merchantId = brandsPosTester.posMerchantId,
            event = inventoryLevel,
            expectedEventCount = 0,
            app = SHOPIFY_SALES_CHANNEL_APP,
        )
    }

    @Test
    fun `inventory metrics fired have resource name attached`() {
        shopifyInventoryService.autoConnectInventory = false
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProductFactory.buildShopifyProduct(0))
        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runShopifyProductPullTasks()

        for (variant in shopifyProduct.variants) {
            shopifyClient.connectAndSetInventoryLevel(
                inventoryItemId = variant.inventoryItemId!!,
                available = 10,
                locationId = shopifyLocationId,
            )
        }

        // fire order.created webhook
        shopifyWebhookService.flushWebhookQueue()

        assertThat(
            metricsClient.getLastMetricByTypeAndIdentifier(
                type = TypedMetric.MetricType.COUNTER,
                name = SHOPIFY_INVENTORY_UPDATE_METRIC_NAME,
            )!!.metric.dimensions,
        ).containsEntry("resource_name", SHOPIFY_WEBHOOK_INVENTORY_UPDATE_JOB_RESOURCE_NAME)
    }

    @Test
    fun `trigger location create & update webhooks`() {
        val posLinkId = brandsPosTester.posLinkId!!
        val location1 = shopifyClient.addLocation(name = "1")
        val location2 = shopifyClient.addLocation(name = "2")
        shopifyWebhookService.flushWebhookQueue()

        transactor.callPrimaryReadOnly { session ->
            val locations = PosLocationQueries.findAllByPosLinkId(session, posLinkId)
            assertThat(locations.map { it.name }).containsExactlyInAnyOrder("main", "1", "2")
            assertThat(locations.map { it.currency }).allMatch { it == "USD" }
        }

        shopifyClient.updateLocation(location1.copy(name = "The best location"))
        shopifyWebhookService.flushWebhookQueue()

        transactor.callPrimaryReadOnly { session ->
            val locations = PosLocationQueries.findAllByPosLinkId(session, posLinkId)
            assertThat(locations.map { it.name }).containsExactlyInAnyOrder("main", "The best location", "2")
            assertThat(locations.map { it.currency }).allMatch { it == "USD" }
        }

        val shopifyProduct = shopifyClient.addProduct(TestShopifyProductFactory.buildShopifyProduct(productIndex = 1, numberOfVariants = 2))
        shopifyWebhookService.flushWebhookQueueAndAdvanceClockAndRunDelayedJobs()
        val shopifyVariant1 = shopifyProduct.variants[0]
        val shopifyVariant2 = shopifyProduct.variants[1]
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyVariant1.inventoryItemId!!,
            available = 10,
            locationId = location1.id!!,
        )
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyVariant2.inventoryItemId!!,
            available = 5,
            locationId = location1.id!!,
        )
        shopifyClient.setInventoryLevel(
            inventoryItemId = shopifyVariant1.inventoryItemId!!,
            available = 10,
            locationId = location2.id!!,
        )
        shopifyWebhookService.flushWebhookQueue()

        transactor.callPrimaryReadOnly { session ->
            assertShopifyInventoryCountProperties(session, posLinkId, location1.id!!, shopifyVariant1.id!!, 10L)
            assertShopifyInventoryCountProperties(session, posLinkId, location1.id!!, shopifyVariant2.id!!, 5L)
            assertShopifyInventoryCountProperties(session, posLinkId, location2.id!!, shopifyVariant1.id!!, 10L)
        }

        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.deactivateLocation(location1.id!!, inventoryInheritedLocationId = location2.id!!)
        shopifyWebhookService.flushWebhookQueue()
        transactor.callPrimaryReadOnly { session ->
            assertShopifyInventoryCountProperties(session, posLinkId, location1.id!!, shopifyVariant1.id!!, null)
            assertShopifyInventoryCountProperties(session, posLinkId, location2.id!!, shopifyVariant1.id!!, 20L)
            assertShopifyInventoryCountProperties(session, posLinkId, location2.id!!, shopifyVariant2.id!!, 5L)
        }
    }

    @Test
    fun `Record kinesis json event when update location by webhooks`() {
        val posLinkId = brandsPosTester.posLinkId!!
        val location1 = shopifyClient.addLocation(name = "1")
        shopifyWebhookService.flushWebhookQueue()

        with(posEntityKinesisJsonTestUtils.getRecordsForEntityType(PosEntity.POS_LOCATION).last()) {
            assertThat(posEntityType).isEqualTo(PosEntityEncodedJsonKinesisRecorder.Companion.PosEntity.POS_LOCATION.name)
            assertThat(posLinkId).isEqualTo(posLinkId)
            assertThat(encodedJson).isEqualTo(Gzip.encodeToBase64String(gson.toJson(location1)))
        }
    }

    private fun pullShopifyLocationAndProducts() {
        jobPublisher.publish(ShopifyProductPullerJob(brandsPosTester.posLinkToken!!))
        jobPublisher.publish(ShopifyLocationPullerJob(brandsPosTester.posLinkToken!!))
    }

    private fun flushWebhookQueueAndClearUpEvents() {
        shopifyWebhookService.flushWebhookQueue()
        posSyncEventListener.clearTrackedEvents()
    }

    private fun assertShopifyInventoryCountProperties(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        locationId: Long,
        shopifyVariantId: Long,
        expectedQuantity: Long?,
    ) {
        with(
            InventoryCountQueries.singleOrNullByPosProductOptionExternalId(
                session = session,
                posLinkId = posLinkId,
                posProductOptionExternalId = shopifyVariantId.toString(),
                locationId = locationId.toString(),
            )!!,
        ) {
            assertThat(location_id).isEqualTo(locationId.toString())
            assertThat(quantity).isEqualTo(expectedQuantity)
        }
    }
}
