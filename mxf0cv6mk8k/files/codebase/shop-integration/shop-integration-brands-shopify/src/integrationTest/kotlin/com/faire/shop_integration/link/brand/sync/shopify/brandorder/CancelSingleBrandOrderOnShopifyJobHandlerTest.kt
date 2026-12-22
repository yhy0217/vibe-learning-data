package com.faire.shop_integration.link.brand.sync.shopify.brandorder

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
import com.faire.proto.shopify.CreateShopifyFulfillmentRequest
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyRefund
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.OrderCancellationSyncPreference
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderMatchTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.util.toShopifyApiTimeString
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.MidJobShopifyTokenExpiry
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
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class CancelSingleBrandOrderOnShopifyJobHandlerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobHandler: CancelSingleBrandOrderOnShopifyJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var midJobShopifyTokenExpiry: MidJobShopifyTokenExpiry

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandOrder: InternalBrandOrder
    private lateinit var orderMatchId: Id<DbFaireBrandOrderMatch>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.toggleAutomaticSkuMatching(true)
        brandsPosTester.togglePushOrderSetting(true)
    }

    @Test
    fun `job skipped if order sync not enabled`() {
        createBrandOrderAndPushToShopify()
        brandsPosTester.togglePushOrderSetting(false)
        val jobRun = runCancelSingleBrandOrderOnShopifyJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order sync not enabled")
        }
    }

    @ParameterizedTest
    @MethodSource("faireToShopifyOrderCancellationSyncDisabledPreferences")
    fun `job skipped if Faire to Shopify order cancellation sync not enabled`(
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        brandsPosTester.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)

        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Faire to Shopify order cancellation sync not enabled")
        }
    }

    @Test
    fun `job skipped for brand order not yet created in shopify`() {
        val brandOrderNotSynced = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(
            brandsPosTester = brandsPosTester,
            syncState = SyncState.START,
        )

        val orderMatchId = transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = brandOrderNotSynced.token!!.toToken(),
            )!!.id
        }

        val jobRun = runCancelSingleBrandOrderOnShopifyJob(orderMatchIdToUse = orderMatchId)
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @Test
    fun `job skipped for brand order not yet cancelled`() {
        createBrandOrderAndPushToShopify()
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrder = FaireBrandOrderQueries.findByToken(session, brandOrder.token!!.toToken())
            assertThat(dbBrandOrder.state).isEqualTo(FaireBrandOrderExternalState.PROCESSING)
        }

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @Test
    fun `job skipped for brand order that was persisted and cancelled before integration was linked`() {
        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()

        // Uninstall and reinstall app
        clock.advance(2, TimeUnit.DAYS)
        brandsPosTester.unlinkPos()
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = brandsPosTester.posMerchantId,
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            assertThat(dbPosLink.linkedAt).isEqualTo(clock.currentInstant())
        }

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Order match(es) with appropriate criteria not found")
        }
    }

    @ParameterizedTest
    @MethodSource("faireToShopifyOrderCancellationSyncEnabledPreferences")
    fun `job can cancel single brand order on Shopify`(
        orderCancellationSyncPreference: OrderCancellationSyncPreference,
    ) {
        brandsPosTester.updateOrderCancellationSyncPreference(orderCancellationSyncPreference)

        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE)
        }

        val cancelledAt = clock.currentInstant().toShopifyApiTimeString()

        val updatedShopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        assertLineItemsInOrderRefund(updatedShopifyOrder.id.toString())

        with(updatedShopifyOrder) {
            assertThat(cancelledAt).isEqualTo(cancelledAt)
            assertThat(cancelReason).isEqualTo(ShopifyOrder.CancelReason.customer)
        }
    }

    @Test
    fun `job cancels order and does not refunds line items that are fulfilled`() {
        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()

        // Simulate fulfilling item on Shopify
        val createFulfillmentRequest = CreateShopifyFulfillmentRequest.Fulfillment(
            lineItemsByFulfillmentOrder = listOf(
                CreateShopifyFulfillmentRequest.Fulfillment.LineItemsByFulfillmentOrder(
                    fulfillmentOrderId = shopifyClient.fulfillmentOrders.values.single().id,
                ),
            ),
        )

        shopifyClient.createShopifyFulfillment(
            posCredentials = PosCredentials(accessToken = "", merchantId = ""),
            fulfillment = createFulfillmentRequest,
        )

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val cancelledAt = clock.currentInstant().toShopifyApiTimeString()

        val updatedShopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        val refund = getShopifyRefundForOrder(updatedShopifyOrder.id.toString())
        assertThat(refund.refundLineItems).isEmpty()

        with(updatedShopifyOrder) {
            assertThat(cancelledAt).isEqualTo(cancelledAt)
            assertThat(cancelReason).isEqualTo(ShopifyOrder.CancelReason.customer)
        }
    }

    @Test
    fun `job cancels order and does not refunds line items that have a fulfillment requested`() {
        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()

        // Simulate requesting fulfillment on Shopify
        shopifyClient.requestFulfillmentForFulfillmentOrder(shopifyClient.fulfillmentOrders.values.single().id!!)

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val cancelledAt = clock.currentInstant().toShopifyApiTimeString()

        val updatedShopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        val refund = getShopifyRefundForOrder(updatedShopifyOrder.id.toString())
        assertThat(refund.refundLineItems).isEmpty()

        with(updatedShopifyOrder) {
            assertThat(cancelledAt).isEqualTo(cancelledAt)
            assertThat(cancelReason).isEqualTo(ShopifyOrder.CancelReason.customer)
        }
    }

    @Test
    fun `job is published on order event`() {
        brandsPosTester.toggleAutomaticSkuMatching(true)
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        val faireProduct = testProducts.faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                brandToken = brandsPosTester.brandToken.id,
            ),
        )
        publishBrandOrderEventAndProcessJobs(brandOrder)
        assertThat(jobPublisher.takePublishedJobs<CancelSingleBrandOrderOnShopifyJob>()).hasSize(1)

        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
        )
        publishBrandOrderEventAndProcessJobs(cancelledBrandOrder)
        assertThat(jobPublisher.takePublishedJobs<CancelSingleBrandOrderOnShopifyJob>()).hasSize(1)

        val deliveredBrandOrder = cancelledBrandOrder.copy(
            state = BrandOrder.State.DELIVERED,
        )
        publishBrandOrderEventAndProcessJobs(deliveredBrandOrder)
        assertThat(jobPublisher.takePublishedJobs<CancelSingleBrandOrderOnShopifyJob>()).hasSize(1)
    }

    @Test
    fun `job sets order sync state to cancellation failed on shopify if cancel endpoint fails with 422`() {
        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()

        shopifyClient.apiFailureOnShopifyCancelOrder = ApiFailure(
            requestMethod = "POST",
            requestUrl = "/cancel",
            httpBody = "error: service unavailable",
            reason = ApiFailureReason.NETWORK_ERROR,
            httpCode = 503,
        )

        // Job run fails, but we do not transition to CANCELLATION_FAILED_ON_SHOPIFY state for non-422 status codes
        val jobRun1 = runCancelSingleBrandOrderOnShopifyJob()
        assertThat(jobRun1.state).isEqualTo(RunState.ABORTED)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = brandOrder.token!!.toToken(),
            )!!
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
        }

        shopifyClient.apiFailureOnShopifyCancelOrder = ApiFailure(
            requestMethod = "POST",
            requestUrl = "/cancel",
            httpBody = "error: Cannot cancel a paid and fulfilled order",
            reason = ApiFailureReason.UNPROCESSABLE_ENTITY,
            httpCode = 422,
        )

        // Job run fails, and we do transition to CANCELLATION_FAILED_ON_SHOPIFY state for 422 status code
        val jobRun2 = runCancelSingleBrandOrderOnShopifyJob()
        assertThat(jobRun2.state).isEqualTo(RunState.ABORTED)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrderMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = brandOrder.token!!.toToken(),
            )!!
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(SyncState.CANCELLATION_FAILED_ON_SHOPIFY)
        }
        assertThat(TestErrorAppender.removeLastMessageContaining("Failed to cancel order with id")).isNotNull()
    }

    @Test
    fun `token that becomes due after the first Shopify call is refreshed once and sent on the rest of the job`() {
        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()
        val expiringToken = midJobShopifyTokenExpiry.makeTokenDueAfterFirstCall(brandsPosTester)

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(shopifyClient.refreshAccessTokenCalls).containsExactly(SHOPIFY_SALES_CHANNEL_APP)
        val refreshedAccessToken = midJobShopifyTokenExpiry.loadAccessToken(brandsPosTester)
        assertThat(refreshedAccessToken).isNotEqualTo(expiringToken.originalAccessToken)
        val sentAccessTokens = shopifyClient.acceptedCalls.map { it.sentAccessToken }
        assertThat(sentAccessTokens.first()).isEqualTo(expiringToken.originalAccessToken)
        assertThat(sentAccessTokens.drop(1)).isNotEmpty().containsOnly(refreshedAccessToken)
        assertThat(expiringToken.scopedAccessTokens.first()).isEqualTo(expiringToken.originalAccessToken)
        assertThat(expiringToken.scopedAccessTokens.drop(1)).isNotEmpty().containsOnly(refreshedAccessToken)
    }

    @Test
    fun `calls after the first refresh pass the refreshed pair from the brand link scope`() {
        createBrandOrderAndPushToShopify()
        createAndPullCancelledFaireOrder()
        val expiringToken = midJobShopifyTokenExpiry.makeTokenDueAtStart(brandsPosTester)

        val jobRun = runCancelSingleBrandOrderOnShopifyJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(shopifyClient.refreshAccessTokenCalls).containsExactly(SHOPIFY_SALES_CHANNEL_APP)
        val refreshedAccessToken = midJobShopifyTokenExpiry.loadAccessToken(brandsPosTester)
        val passedAccessTokens = shopifyClient.acceptedCalls.map { it.passedAccessToken }
        assertThat(passedAccessTokens.first()).isEqualTo(expiringToken.originalAccessToken)
        assertThat(passedAccessTokens.drop(1)).isNotEmpty().containsOnly(refreshedAccessToken)
    }

    private fun assertLineItemsInOrderRefund(orderId: String) {
        val refund = getShopifyRefundForOrder(orderId)

        val fulfillmentOrder = shopifyClient.fulfillmentOrders.values.single { it.orderId.toString() == orderId }
        val fulfillmentOrderLineItems = fulfillmentOrder.lineItems

        assertThat(refund.refundLineItems.map { it.lineItemId })
            .containsExactlyInAnyOrderElementsOf(fulfillmentOrderLineItems.map { it.lineItemId })

        for (refundLineItem in refund.refundLineItems) {
            val fulfillmentOrderLineItem = fulfillmentOrderLineItems.single { it.lineItemId == refundLineItem.lineItemId }
            with(refundLineItem) {
                assertThat(locationId).isEqualTo(fulfillmentOrder.assignedLocationId)
                assertThat(quantity).isEqualTo(fulfillmentOrderLineItem.fulfillableQuantity)
                assertThat(restockType).isEqualTo(ShopifyRefund.RefundLineItem.RestockType.cancel)
            }
        }
    }

    private fun getShopifyRefundForOrder(orderId: String): ShopifyRefund {
        return shopifyClient.getShopifyRefunds(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            orderId = orderId,
        ).refunds.single()
    }

    private fun runCancelSingleBrandOrderOnShopifyJob(
        brandsPosTesterToUse: BrandsPosTester = brandsPosTester,
        orderMatchIdToUse: Id<DbFaireBrandOrderMatch> = orderMatchId,
    ): JobRun {
        return brandsPosTesterToUse.inBrandLinkScope {
            jobHandler.handleInTokenScope(
                CancelSingleBrandOrderOnShopifyJob(brandsPosTester.brandLinkToken!!, orderMatchIdToUse),
            )
        }
    }

    private fun createBrandOrderAndPushToShopify(
        brandsPosTesterToUse: BrandsPosTester = brandsPosTester,
    ) {
        brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTesterToUse)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            orderMatchId = dbBrandOrderMatch.id
        }
    }

    private fun createAndPullCancelledFaireOrder() {
        val cancelledBrandOrder = brandOrder.copy(
            state = BrandOrder.State.CANCELED,
            cancelReason = BrandOrder.CancelReason.REQUESTED_BY_RETAILER,
        )
        brandFaireInternalClient.updateOrder(cancelledBrandOrder)
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
    }

    private fun publishBrandOrderEventAndProcessJobs(brandOrder: InternalBrandOrder) {
        brandsPosTester.publishFaireOrderEvent(brandOrder)
        // get past jitter
        clock.advance(1, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()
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
