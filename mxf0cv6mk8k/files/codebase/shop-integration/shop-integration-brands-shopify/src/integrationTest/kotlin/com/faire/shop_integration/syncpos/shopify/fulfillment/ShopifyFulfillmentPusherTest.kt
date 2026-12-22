package com.faire.shop_integration.syncpos.shopify.fulfillment

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyFulfillment
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalShipment
import com.faire.shipments.ShipmentCarrier
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.shop_integration.syncpos.shopify.ShopifyFulfillmentStatus
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyFulfillmentPusherTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var faireProduct: Product

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandsPosTester.toggleAutomaticSkuMatching(true)
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(2, TimeUnit.HOURS)

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        faireProduct = testProducts.faireProducts.single()
    }

    @Test
    fun `task auto pushes fulfillments for all brand orders`() {
        val brandOrders = mutableListOf<InternalBrandOrder>()
        repeat(3) { brandOrders.add(createProcessingFaireBrandOrder()) }

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        for (index in 1..brandOrders.size) {
            val shippedBrandOrder = brandOrders[index - 1].copy(
                state = BrandOrder.State.SHIPPED,
                shipments = listOf(
                    InternalShipment(
                        token = "s_shipment$index",
                        trackingCode = "tracking_$index",
                    ),
                ),
            )
            brandFaireInternalClient.updateOrder(shippedBrandOrder)
        }

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        var shopifyOrders = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders

        var shopifyTrackingNumbers = shopifyOrders.flatMap { it.fulfillments }.mapNotNull { it.trackingNumber }
        assertThat(shopifyTrackingNumbers).containsExactlyInAnyOrder("tracking_1", "tracking_2", "tracking_3")

        // Doesn't sync fulfillments again if they were already synced
        for (index in 1..brandOrders.size) {
            val shippedBrandOrder = brandOrders[index - 1].copy(
                state = BrandOrder.State.SHIPPED,
                shipments = listOf(
                    InternalShipment(
                        token = "s_shipment$index",
                        trackingCode = "new_$index",
                    ),
                ),
            )
            brandFaireInternalClient.updateOrder(shippedBrandOrder)
        }

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        shopifyOrders = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders

        shopifyTrackingNumbers = shopifyOrders.flatMap { it.fulfillments }.mapNotNull { it.trackingNumber }
        assertThat(shopifyTrackingNumbers).containsExactlyInAnyOrder("tracking_1", "tracking_2", "tracking_3")
    }

    @Test
    fun `push fulfillments for manually synced order`() {
        brandsPosTester.togglePushOrderSetting(false)

        val brandOrder = createProcessingFaireBrandOrder()
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_1",
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)
        manuallySyncOrder(brandOrder.token!!)

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        assertThat(shopifyOrder.fulfillments.single().trackingNumber).isEqualTo("tracking_1")
    }

    @Test
    fun `push fulfillments for manually synced order that was placed before shopify integration was linked`() {
        brandsPosTester.togglePushOrderSetting(false)

        val brandOrder = createProcessingFaireBrandOrder()
        clock.advance(2, TimeUnit.DAYS)

        // Uninstall and reinstall app
        brandsPosTester.unlinkPos()
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandsPosTester.brandToken,
            brandsPosTester.posMerchantId,
        )
        brandsPosTester.completeIntegrationOnboarding()

        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_1",
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)
        manuallySyncOrder(brandOrder.token!!)

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        assertThat(shopifyOrder.fulfillments.single().trackingNumber).isEqualTo("tracking_1")
    }

    @Test
    fun `do not push fulfillments for order that was manually synced before shopify integration was linked`() {
        brandsPosTester.togglePushOrderSetting(false)

        val brandOrder = createProcessingFaireBrandOrder()
        manuallySyncOrder(brandOrder.token!!)

        clock.advance(2, TimeUnit.DAYS)

        assertThat(
            shopifyClient.getOrders(
                previousResponse = null,
                updatedAtMin = null,
                limit = 50,
            ).response.orders,
        ).hasSize(1)

        // Uninstall and reinstall app
        brandsPosTester.unlinkPos()
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandsPosTester.brandToken,
            brandsPosTester.posMerchantId,
        )

        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_1",
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        assertThat(shopifyOrder.fulfillments).isEmpty()
    }

    @Test
    fun `skip fulfillment push when preference is integration to faire only`() {
        // Set preference to only allow Shopify -> Faire sync
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
            )!!
            dbBrandLink.enableShopifyFulfillmentSync()
            session.update(dbBrandLink)
        }

        val brandOrder = createProcessingFaireBrandOrder()

        // First create the order in Shopify
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Verify order exists in Shopify with no fulfillments
        val shopifyOrderBefore = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrderBefore.fulfillments).isEmpty()

        // Then update to SHIPPED with shipments
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_123",
                    provider = ShipmentCarrier.USPS.name,
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Verify no fulfillments were pushed
        val shopifyOrderAfter = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrderAfter.fulfillments).isEmpty()
    }

    @Test
    fun `skip fulfillment push when bidirectional sync and shipments match existing fulfillments`() {
        // Set preference to bidirectional sync
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
            )!!
            dbBrandLink.enableBidirectionalFulfillmentSync()
            session.update(dbBrandLink)
        }

        val brandOrder = createProcessingFaireBrandOrder()

        // Step 1: Faire order synced to Shopify
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Verify order exists in Shopify with no fulfillments
        var shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrder.fulfillments).isEmpty()

        // Step 2: Brand added fulfillment on Shopify and got synced to Faire
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            shopifyOrder.copy(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1001L,
                        trackingCompany = "USPS",
                        trackingNumber = "tracking_123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
                updatedAt = clock.currentInstant().toString(),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        // Step 3: Faire moved the order to SHIPPED with equivalent shipment
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_123",
                    provider = ShipmentCarrier.USPS.name,
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Step 4: Verify we don't send request with fulfillment to Shopify
        shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrder.fulfillments).hasSize(1)
        assertThat(shopifyOrder.fulfillments.single().trackingNumber).isEqualTo("tracking_123")
    }

    @Test
    fun `push fulfillment when bidirectional sync and existing fulfillment is cancelled`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
            )!!
            dbBrandLink.enableBidirectionalFulfillmentSync()
            session.update(dbBrandLink)
        }

        val brandOrder = createProcessingFaireBrandOrder()

        // Step 1: Faire order synced to Shopify
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        var shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrder.fulfillments).isEmpty()

        // Step 2: Brand had a cancelled fulfillment on Shopify (same tracking Faire will have)
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            shopifyOrder.copy(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1003L,
                        trackingCompany = "USPS",
                        trackingNumber = "tracking_123",
                        status = ShopifyFulfillmentStatus.CANCELLED.value,
                    ),
                ),
                updatedAt = clock.currentInstant().toString(),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        // Step 3: Faire moved to SHIPPED with same tracking (cancelled doesn't count as match)
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_123",
                    provider = ShipmentCarrier.USPS.name,
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Step 4: We pushed because cancelled is excluded from diff; Shopify has both (cancelled + new success) = 2 fulfillments
        shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrder.fulfillments).hasSize(2)
        val successFulfillment = shopifyOrder.fulfillments.single { it.status == ShopifyFulfillmentStatus.SUCCESS.value }
        assertThat(successFulfillment.trackingNumber).isEqualTo("tracking_123")
        assertThat(
            shopifyOrder.fulfillments.single {
                it.status == ShopifyFulfillmentStatus.CANCELLED.value
            }.trackingNumber,
        ).isEqualTo("tracking_123")
    }

    @Test
    fun `push fulfillment when bidirectional sync and shipments differ from existing fulfillments`() {
        // Set preference to bidirectional sync
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
            )!!
            dbBrandLink.enableBidirectionalFulfillmentSync()
            session.update(dbBrandLink)
        }

        val brandOrder = createProcessingFaireBrandOrder()

        // Step 1: Faire order synced to Shopify
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Verify order exists in Shopify with no fulfillments
        var shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrder.fulfillments).isEmpty()

        // Step 2: Brand added fulfillment on Shopify and got synced to Faire
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            shopifyOrder.copy(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1002L,
                        trackingCompany = "USPS",
                        trackingNumber = "tracking_123",
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
                updatedAt = clock.currentInstant().toString(),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        // Step 3: Faire moved the order to SHIPPED with different shipment
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_456",
                    provider = ShipmentCarrier.FEDEX.name,
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Step 4: Verify Shopify got updated because there's a diff
        shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        val trackingNumbers = shopifyOrder.fulfillments.mapNotNull { it.trackingNumber }
        assertThat(trackingNumbers).containsExactlyInAnyOrder("tracking_123", "tracking_456")
    }

    @Test
    fun `skip fulfillment push when bidirectional sync and existing fulfillment has multiple tracking numbers matching Faire`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
            )!!
            dbBrandLink.enableBidirectionalFulfillmentSync()
            session.update(dbBrandLink)
        }

        val brandOrder = createProcessingFaireBrandOrder()

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        var shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrder.fulfillments).isEmpty()

        // Shopify has one fulfillment with multiple tracking numbers; pull so DB has it
        clock.advance(1, TimeUnit.HOURS)
        shopifyClient.updateOrder(
            shopifyOrder.copy(
                fulfillments = listOf(
                    ShopifyFulfillment(
                        id = 1004L,
                        trackingCompany = "USPS",
                        trackingNumber = "tracking_123",
                        trackingNumbers = listOf("tracking_123", "tracking_456"),
                        status = ShopifyFulfillmentStatus.SUCCESS.value,
                    ),
                ),
                updatedAt = clock.currentInstant().toString(),
            ),
        )
        taskRunner.runTask<ShopifyOrderPullerTask>()

        // Faire has two shipments matching the expanded list
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_123",
                    provider = ShipmentCarrier.USPS.name,
                ),
                InternalShipment(
                    token = "s_shipment2",
                    trackingCode = "tracking_456",
                    provider = ShipmentCarrier.USPS.name,
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // No diff: we skip push; Shopify still has the single fulfillment (no duplicate created)
        shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrder.fulfillments).hasSize(1)
        assertThat(shopifyOrder.fulfillments.single().trackingNumbers).containsExactlyInAnyOrder("tracking_123", "tracking_456")
    }

    @Test
    fun `push fulfillment when faire to integration only preference`() {
        // Set preference to only allow Faire -> Shopify sync
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session = session,
                posLinkToken = brandsPosTester.posLinkToken!!,
            )!!
            dbBrandLink.disableShopifyFulfillmentSync()
            session.update(dbBrandLink)
        }

        val brandOrder = createProcessingFaireBrandOrder()

        // First create the order in Shopify
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Verify order exists in Shopify with no fulfillments
        val shopifyOrderBefore = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrderBefore.fulfillments).isEmpty()

        // Then update to SHIPPED with shipments
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "tracking_789",
                    provider = ShipmentCarrier.USPS.name,
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        // Verify fulfillment was pushed
        val shopifyOrderAfter = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()
        assertThat(shopifyOrderAfter.fulfillments.single().trackingNumber).isEqualTo("tracking_789")
    }

    private fun createProcessingFaireBrandOrder(): InternalBrandOrder {
        return brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 1,
                        brandPriceCents = 5_00L,
                    ),
                ),
                brandToken = brandsPosTester.brandToken.id,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
    }

    private fun manuallySyncOrder(brandOrderToken: String) {
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.requestManualSync(brandOrderToken)

        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
    }
}
