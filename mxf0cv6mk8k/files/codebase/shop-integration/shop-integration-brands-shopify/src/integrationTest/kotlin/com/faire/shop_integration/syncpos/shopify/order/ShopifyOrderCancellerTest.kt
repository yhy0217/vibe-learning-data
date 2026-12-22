package com.faire.shop_integration.syncpos.shopify.order

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyRefund.RefundLineItem.RestockType.cancel
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.persistence.DbShopifySalesChannelMigrationInfo
import com.faire.shop_integration.util.toShopifyApiTimeString
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class ShopifyOrderCancellerTest {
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

    @ParameterizedTest
    @MethodSource("faireToShopifyOrderCancellationSyncEnabledPreferences")
    fun `task auto cancels all brand orders that need to be cancelled`(
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        brandsPosTester.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)

        val brandOrders = mutableListOf<InternalBrandOrder>()
        repeat(3) { brandOrders.add(createProcessingFaireBrandOrder()) }

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        for (brandOrder in brandOrders) {
            val cancelledBrandOrder = brandOrder.copy(
                state = BrandOrder.State.CANCELED,
                cancelReason = BrandOrder.CancelReason.ITEM_OUT_OF_STOCK,
            )
            brandFaireInternalClient.updateOrder(cancelledBrandOrder)
        }

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val shopifyOrders = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders

        val cancelledAt = clock.currentInstant().toShopifyApiTimeString()

        for (shopifyOrder in shopifyOrders) {
            with(shopifyOrder) {
                assertThat(cancelledAt).isEqualTo(cancelledAt)
                assertThat(cancelReason).isEqualTo(ShopifyOrder.CancelReason.inventory)
            }

            val refund = shopifyClient.getShopifyRefunds(
                posCredentials = PosCredentials(
                    accessToken = brandsPosTester.posAccessToken,
                    merchantId = brandsPosTester.posMerchantId,
                ),
                orderId = shopifyOrder.id.toString(),
            ).refunds.single()

            val fulfillmentOrder = shopifyClient.fulfillmentOrders.values.single { it.orderId == shopifyOrder.id }
            val fulfillmentOrderLineItem = fulfillmentOrder.lineItems.single()
            with(refund.refundLineItems.single()) {
                assertThat(locationId).isEqualTo(fulfillmentOrder.assignedLocationId)
                assertThat(quantity).isEqualTo(fulfillmentOrderLineItem.fulfillableQuantity)
                assertThat(lineItemId).isEqualTo(fulfillmentOrderLineItem.lineItemId)
                assertThat(restockType).isEqualTo(cancel)
            }
        }

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatches = session.createYawnCriteria(DbFaireBrandOrderMatchTable).list()
            for (dbBrandOrderMatch in dbBrandOrderMatches) {
                assertThat(dbBrandOrderMatch.sync_state).isEqualTo(CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE)
            }
        }
    }

    @ParameterizedTest
    @MethodSource("faireToShopifyOrderCancellationSyncDisabledPreferences")
    fun `task doesn't auto cancel orders if Faire to Shopify order cancellation sync is not enabled`(
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        brandsPosTester.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)

        val brandOrder = createProcessingFaireBrandOrder()

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.ITEM_OUT_OF_STOCK,
        )

        brandFaireInternalClient.updateOrder(cancelledBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        with(shopifyOrder) {
            assertThat(cancelledAt).isNull()
            assertThat(cancelReason).isNull()
        }
    }

    @ParameterizedTest
    @MethodSource("faireToShopifyOrderCancellationSyncDisabledPreferences")
    fun `cancel manually synced orders when auto push is off`(
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        brandsPosTester.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)
        brandsPosTester.togglePushOrderSetting(false)

        val brandOrder = createProcessingFaireBrandOrder()
        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.BRAND_INITIATED_OTHER,
        )
        brandFaireInternalClient.updateOrder(cancelledBrandOrder)
        manuallySyncOrder(brandOrder.token!!)

        val cancelledAt = clock.currentInstant().toShopifyApiTimeString()

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        with(shopifyOrder) {
            assertThat(cancelledAt).isEqualTo(cancelledAt)
            assertThat(cancelReason).isEqualTo(ShopifyOrder.CancelReason.other)
        }
    }

    @Test
    fun `do not cancel orders that were processing more than 60 days ago`() {
        val brandOrder = createProcessingFaireBrandOrder()

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        clock.advance(Duration.ofDays(61))

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.REQUESTED_BY_RETAILER,
        )
        brandFaireInternalClient.updateOrder(cancelledBrandOrder)

        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        with(shopifyOrder) {
            assertThat(cancelledAt).isNull()
            assertThat(cancelReason).isNull()
        }
    }

    @Test
    fun `cancel manually synced order that was processing before shopify integration was linked`() {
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

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.REQUESTED_BY_RETAILER,
        )
        brandFaireInternalClient.updateOrder(cancelledBrandOrder)
        manuallySyncOrder(brandOrder.token!!)

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        val cancelledAt = clock.currentInstant().toShopifyApiTimeString()

        with(shopifyOrder) {
            assertThat(cancelledAt).isEqualTo(cancelledAt)
            assertThat(cancelReason).isEqualTo(ShopifyOrder.CancelReason.customer)
        }
    }

    @Test
    fun `do not cancel manually synced order that was processing more than 60 days before shopify integration was linked`() {
        brandsPosTester.togglePushOrderSetting(false)

        val brandOrder = createProcessingFaireBrandOrder()
        clock.advance(61, TimeUnit.DAYS)

        // Uninstall and reinstall app
        brandsPosTester.unlinkPos()
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandsPosTester.brandToken,
            brandsPosTester.posMerchantId,
        )
        brandsPosTester.completeIntegrationOnboarding()

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
        )
        brandFaireInternalClient.updateOrder(cancelledBrandOrder)
        manuallySyncOrder(brandOrder.token!!)

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        with(shopifyOrder) {
            assertThat(cancelledAt).isNull()
            assertThat(cancelReason).isNull()
        }
    }

    @Test
    fun `do not cancel order that was manually synced before shopify integration was linked`() {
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

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.ORDER_TOO_SMALL,
        )
        brandFaireInternalClient.updateOrder(cancelledBrandOrder)

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        with(shopifyOrder) {
            assertThat(cancelledAt).isNull()
            assertThat(cancelReason).isNull()
        }
    }

    @Test
    fun `do not auto cancel orders that were processing before the integration was migrated`() {
        val brandOrder = createProcessingFaireBrandOrder()

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        clock.advance(2, TimeUnit.HOURS)

        // Hacky way to simulate a migration
        transactor.callPrimary { session ->
            val dbSalesChannelMigrationInfo = DbShopifySalesChannelMigrationInfo(brandsPosTester.posLinkId!!, "random_token")
            session.save(dbSalesChannelMigrationInfo)
            dbSalesChannelMigrationInfo.id
        }

        clock.advance(2, TimeUnit.HOURS)

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.CHANGE_REPLACE_ORDER,
        )

        brandFaireInternalClient.updateOrder(cancelledBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        with(shopifyOrder) {
            assertThat(cancelledAt).isNull()
            assertThat(cancelReason).isNull()
        }
    }

    @Test
    fun `auto cancel orders that are processing after the integration is migrated`() {
        // Hacky way to simulate a migration
        transactor.callPrimary { session ->
            val dbSalesChannelMigrationInfo = DbShopifySalesChannelMigrationInfo(brandsPosTester.posLinkId!!, "random_token")
            session.save(dbSalesChannelMigrationInfo)
            dbSalesChannelMigrationInfo.id
        }

        clock.advance(2, TimeUnit.HOURS)

        val brandOrder = createProcessingFaireBrandOrder()

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        clock.advance(2, TimeUnit.HOURS)

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.REQUESTED_BY_RETAILER,
        )

        brandFaireInternalClient.updateOrder(cancelledBrandOrder)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val shopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        val cancelledAt = clock.currentInstant().toShopifyApiTimeString()

        with(shopifyOrder) {
            assertThat(cancelledAt).isEqualTo(cancelledAt)
            assertThat(cancelReason).isEqualTo(ShopifyOrder.CancelReason.customer)
        }
    }

    private fun manuallySyncOrder(brandOrderToken: String) {
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.requestManualSync(brandOrderToken)

        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
    }

    private fun createProcessingFaireBrandOrder(): InternalBrandOrder {
        return brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 1,
                    ),
                ),
                brandToken = brandsPosTester.brandToken.id,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
    }

    companion object {
        @JvmStatic
        fun faireToShopifyOrderCancellationSyncEnabledPreferences(): List<Arguments> {
            return listOf(
                Arguments.of(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE),
                Arguments.of(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION),
            )
        }

        @JvmStatic
        fun faireToShopifyOrderCancellationSyncDisabledPreferences(): List<Arguments> {
            return listOf(
                Arguments.of(OrderCancellationSyncPreference.INTEGRATION_TO_FAIRE),
                Arguments.of(OrderCancellationSyncPreference.OFF),
            )
        }
    }
}
