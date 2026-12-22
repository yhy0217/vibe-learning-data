package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.shopify.ShopifyOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderMatchTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class FaireBrandOrderCancellerJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobHandler: FaireBrandOrderCancellerJobHandler

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandOrder: InternalBrandOrder
    private lateinit var orderMatchId: Id<DbFaireBrandOrderMatch>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        brandsPosTester.toggleAutomaticSkuMatching(true)
        brandsPosTester.togglePushOrderSetting(true)

        shopifyWebhookService.toggleWebhooks(true)
    }

    @Test
    fun `job skipped when there are no brand orders pending cancellation`() {
        val jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @ParameterizedTest
    @MethodSource("cancelBrandOrderTestCases")
    fun `cancels brand orders that are pending cancellation on Faire`(
        shopifyOrderCancelReason: ShopifyOrder.CancelReason,
        brandOrderCancelReason: BrandOrder.CancelReason,
    ) {
        createBrandOrderAndPushToShopify()
        cancelOrder(
            cancelReason = shopifyOrderCancelReason,
        )

        var jobRun = runFaireBrandOrderCancellerJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertBackendMonolithStateAndCancelReasonForBrandOrder(BrandOrder.State.CANCELED, brandOrderCancelReason)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).list().single()
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE)
        }

        // Running again should not do anything
        jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @ParameterizedTest
    @MethodSource("shopifyToFaireOrderCancellationSyncEnabledPreferences")
    fun `cancels brand orders that are pending cancellation on Faire when Shopify to Faire order cancellation sync is enabled`(
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        brandsPosTester.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)
        createBrandOrderAndPushToShopify()
        cancelOrder()

        assertBackendMonolithStateAndCancelReasonForBrandOrder(BrandOrder.State.PROCESSING)

        val jobRun = runFaireBrandOrderCancellerJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertBackendMonolithStateAndCancelReasonForBrandOrder(
            expectedState = BrandOrder.State.CANCELED,
            expectedCancelReason = BrandOrder.CancelReason.SHOPIFY_OTHER,
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).list().single()
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE)
        }
    }

    @Test
    fun `doesn't cancel brand orders on Faire when order sync is off`() {
        brandsPosTester.togglePushOrderSetting(false)

        val jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order sync not enabled")
        }
    }

    @ParameterizedTest
    @MethodSource("shopifyToFaireOrderCancellationSyncDisabledPreferences")
    fun `doesn't cancel brand orders on Faire when Shopify to Faire order cancellation sync is not enabled`(
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        brandsPosTester.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)
        createBrandOrderAndPushToShopify()
        cancelOrder()

        assertBackendMonolithStateAndCancelReasonForBrandOrder(BrandOrder.State.PROCESSING)

        val jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Shopify to Faire order cancellation sync not enabled")
        }

        assertBackendMonolithStateAndCancelReasonForBrandOrder(BrandOrder.State.PROCESSING)
    }

    @Test
    fun `does not cancel brand orders that are not cancellable on Faire due to business logic`() {
        createBrandOrderAndPushToShopify(
            orderState = BrandOrder.State.SHIPPED,
        )
        cancelOrder()

        var jobRun = runFaireBrandOrderCancellerJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertBackendMonolithStateAndCancelReasonForBrandOrder(BrandOrder.State.SHIPPED)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).list().single()
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.CANCELLATION_FAILED_ON_FAIRE)
        }

        // Running again should not do anything
        jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @Test
    fun `does not cancel brand orders that were cancelled on Shopify over 6 hours ago`() {
        createBrandOrderAndPushToShopify()
        cancelOrder(
            cancelledAt = clock.currentInstant().minus(7, ChronoUnit.HOURS).toString(),
        )

        val jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @Test
    fun `pos orders missing a cancel reason are skipped when syncing order cancellations to Faire`() {
        createBrandOrderAndPushToShopify()
        cancelOrder(
            cancelReason = null,
        )

        val jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @Test
    fun `handle API failures encountered when attempting to cancel orders gracefully`() {
        createBrandOrderAndPushToShopify()
        cancelOrder()

        brandFaireInternalClient.cancelBrandOrderApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/orders/cancel",
                message = "Requested API failure",
                reason = ApiFailureReason.NETWORK_ERROR,
            ),
        )

        var jobRun = runFaireBrandOrderCancellerJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).contains("Failed to cancel brand orders", "${brandOrder.token}", "on Faire")
        }

        brandFaireInternalClient.cancelBrandOrderApiFailureException = null

        // Next time job is run it should cancel the order if no API failures are encountered
        jobRun = runFaireBrandOrderCancellerJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertBackendMonolithStateAndCancelReasonForBrandOrder(
            expectedState = BrandOrder.State.CANCELED,
            expectedCancelReason = BrandOrder.CancelReason.SHOPIFY_OTHER,
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).list().single()
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE)
        }
    }

    @Test
    fun `do not publish inventory pusher job for pos options in orders if brand has inventory sync disabled`() {
        brandsPosTester.toggleInventorySyncSetting(false)
        createBrandOrderAndPushToShopify()
        cancelOrder()

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()

        val jobRun = runFaireBrandOrderCancellerJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
    }

    @Test
    fun `do not publish inventory pusher job for pos options in orders if order cancellation fails due to business logic`() {
        brandsPosTester.toggleInventorySyncSetting(true)
        createBrandOrderAndPushToShopify(
            orderState = BrandOrder.State.SHIPPED,
        )
        cancelOrder()

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()

        val jobRun = runFaireBrandOrderCancellerJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
    }

    @Test
    fun `publish inventory pusher job for pos options in order if brand has inventory sync enabled`() {
        brandsPosTester.toggleInventorySyncSetting(true)
        createBrandOrderAndPushToShopify()
        cancelOrder()

        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()

        val jobRun = runFaireBrandOrderCancellerJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val posOptionId = transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbPosProductOptionTable).list().single().id
        }

        val pushFaireBrandInventoryForPosOptionsJob =
            jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>().single()
        with(pushFaireBrandInventoryForPosOptionsJob) {
            assertThat(triggeredBy).isEqualTo(FaireInventoryUpdater.InventoryPushType.ORDER_CANCELLED)
            assertThat(posProductOptionIds.single()).isEqualTo(posOptionId)
        }
    }

    private fun cancelOrder(
        cancelledAt: String = clock.currentInstant().toString(),
        cancelReason: ShopifyOrder.CancelReason? = ShopifyOrder.CancelReason.other,
    ) {
        val cancelledShopifyOrder = shopifyClient.orders.values.single().copy(
            cancelledAt = cancelledAt,
            cancelReason = cancelReason,
        )

        clock.advance(2, TimeUnit.HOURS)

        updateOrder(cancelledShopifyOrder)
    }

    private fun updateOrder(
        order: ShopifyOrder,
    ) {
        shopifyClient.updateOrder(
            posCredentials = PosCredentials(accessToken = "", merchantId = ""),
            order = order,
        )
        /**
         * When an order is cancelled on Shopify, we receive a webhook and persist the order in the database. We emit an
         * ORDER_CANCELLED pos sync event, which results in a publishing of [CancelSingleFaireBrandOrderJob] and should
         * automatically cancel the brand order on Faire under the right conditions. Here, we explicitly want that process
         * to fail, so that we can fallback to cancelling the order on Faire using [FaireBrandOrderCancellerJob].
         * [FaireBrandOrderCancellerJob] is a fallback to the event-based sync anyways, so this mimics what will actually
         * happen in production.
         */
        brandFaireInternalClient.cancelBrandOrderApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/orders/cancel",
                message = "Requested API failure",
                reason = ApiFailureReason.NETWORK_ERROR,
            ),
        )
        shopifyWebhookService.flushWebhookQueue()
        TestErrorAppender.removeLastMessageContaining("Failed to cancel brand order ${brandOrder.token} on Faire.")
        brandFaireInternalClient.cancelBrandOrderApiFailureException = null
    }

    private fun runFaireBrandOrderCancellerJob(
        brandsPosTesterToUse: BrandsPosTester = brandsPosTester,
    ): JobRun {
        return brandsPosTesterToUse.inBrandLinkScope {
            jobHandler.handleInTokenScope(
                FaireBrandOrderCancellerJob(brandsPosTester.brandToken),
            )
        }
    }

    private fun createBrandOrderAndPushToShopify(
        brandsPosTesterToUse: BrandsPosTester = brandsPosTester,
        orderState: BrandOrder.State = BrandOrder.State.PROCESSING,
    ) {
        brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(
            brandsPosTester = brandsPosTesterToUse,
            orderState = orderState,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            orderMatchId = dbBrandOrderMatch.id
        }
    }

    private fun assertBackendMonolithStateAndCancelReasonForBrandOrder(
        expectedState: BrandOrder.State,
        expectedCancelReason: BrandOrder.CancelReason? = null,
    ) {
        with(brandFaireInternalClient.getBrandOrder(brandOrder.token!!.toToken()).brandOrder!!) {
            assertThat(state).isEqualTo(expectedState)
            assertThat(cancelReason).isEqualTo(expectedCancelReason)
        }
    }

    companion object {
        @JvmStatic
        fun cancelBrandOrderTestCases(): List<Arguments> {
            return listOf(
                Arguments.of(ShopifyOrder.CancelReason.customer, BrandOrder.CancelReason.REQUESTED_BY_RETAILER),
                Arguments.of(ShopifyOrder.CancelReason.fraud, BrandOrder.CancelReason.SHOPIFY_OTHER),
                Arguments.of(ShopifyOrder.CancelReason.inventory, BrandOrder.CancelReason.ITEM_OUT_OF_STOCK),
                Arguments.of(ShopifyOrder.CancelReason.declined, BrandOrder.CancelReason.SHOPIFY_OTHER),
                Arguments.of(ShopifyOrder.CancelReason.staff, BrandOrder.CancelReason.SHOPIFY_OTHER),
                Arguments.of(ShopifyOrder.CancelReason.other, BrandOrder.CancelReason.SHOPIFY_OTHER),
            )
        }

        @JvmStatic
        fun shopifyToFaireOrderCancellationSyncEnabledPreferences(): List<Arguments> {
            return listOf(
                Arguments.of(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE),
                Arguments.of(OrderCancellationSyncPreference.INTEGRATION_TO_FAIRE),
            )
        }

        @JvmStatic
        fun shopifyToFaireOrderCancellationSyncDisabledPreferences(): List<Arguments> {
            return listOf(
                Arguments.of(OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION),
                Arguments.of(OrderCancellationSyncPreference.OFF),
            )
        }
    }
}
