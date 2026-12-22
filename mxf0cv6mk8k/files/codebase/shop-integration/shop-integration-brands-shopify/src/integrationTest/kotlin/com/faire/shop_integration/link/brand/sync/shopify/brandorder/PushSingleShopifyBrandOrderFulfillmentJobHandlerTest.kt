package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.shopify.CreateShopifyFulfillmentRequest
import com.faire.proto.shopify.ShopifyErrorResponse
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalShipment
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderMatchTestHelper
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.syncpos.CallContext
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient.Companion.FULFILLMENT_ORDERS_SINGLE_PERMISSION_MISSING_ERROR
import com.faire.shop_integration.syncpos.shopify.client.ShopifyPosInsufficientScopesErrorListener
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class PushSingleShopifyBrandOrderFulfillmentJobHandlerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandShopifyOrderMatchTestHelper: BrandShopifyOrderMatchTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobHandler: PushSingleShopifyBrandOrderFulfillmentJobHandler

    @Inject
    private lateinit var insufficientScopesListener: ShopifyPosInsufficientScopesErrorListener

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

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
        createBrandOrderAndPushToShopify()
    }

    @Test
    fun `job skipped for pos link missing required capabilities`() {
        // Simulate insufficient scope error to remove fulfillment push capability
        val request = Request.Builder()
            .url("https://test.myshopify.com/admin/api/2022-10/fulfillments.json")
            .method("POST", "".toRequestBody("application/json".toMediaType()))
            .build()
        val errorMessage = FULFILLMENT_ORDERS_SINGLE_PERMISSION_MISSING_ERROR
        insufficientScopesListener.onApiError(
            request = request,
            error = ShopifyErrorResponse(errorMessage),
            context = CallContext(brandsPosTester.posCredentials),
        )

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Missing capabilities for fulfillment sync")
    }

    @Test
    fun `job skipped if order sync not enabled`() {
        brandsPosTester.togglePushOrderSetting(false)
        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Order sync not enabled")
    }

    @Test
    fun `job skipped for brand order not yet created in shopify`() {
        val brandOrderNotSynced = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(
            brandsPosTester = brandsPosTester,
            syncState = DbFaireBrandOrderMatch.SyncState.START,
        )

        val orderMatchId = transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                brandOrderToken = brandOrderNotSynced.token!!.toToken(),
            )!!.id
        }

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob(orderMatchIdToUse = orderMatchId)
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Order match(es) with appropriate criteria not found")
    }

    @Test
    fun `job skipped for brand order not yet shipped`() {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrder = FaireBrandOrderQueries.findByToken(session, brandOrder.token!!.toToken())
            assertThat(dbBrandOrder.state).isEqualTo(FaireBrandOrderExternalState.PROCESSING)
        }

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Order match(es) with appropriate criteria not found")
    }

    @Test
    fun `job skipped for brand order that was shipped before integration was linked`() {
        createShipmentsAndPullFaireOrders()

        // Uninstall and reinstall app
        clock.advance(2, TimeUnit.DAYS)
        brandsPosTester.unlinkPos()
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandsPosTester.brandToken,
            brandsPosTester.posMerchantId,
        )

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            assertThat(dbPosLink.linkedAt).isEqualTo(clock.currentInstant())
        }

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Order match(es) with appropriate criteria not found")
    }

    @Test
    fun `job can push fulfillments for single brand order to Shopify`() {
        createShipmentsAndPullFaireOrders()

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.FULFILLMENT_PERSISTED)
        }

        val updatedShopifyOrder = shopifyClient.getOrders(
            previousResponse = null,
            updatedAtMin = null,
            limit = 50,
        ).response.orders.single()

        assertThat(updatedShopifyOrder.fulfillments.single().trackingNumber).isEqualTo("12345")
    }

    @Test
    fun `token that becomes due after the first Shopify call is refreshed once and sent on the rest of the job`() {
        createShipmentsAndPullFaireOrders()
        val expiringToken = midJobShopifyTokenExpiry.makeTokenDueAfterFirstCall(brandsPosTester)

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertSingleOrderFulfillmentPersisted()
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
        createShipmentsAndPullFaireOrders()
        val expiringToken = midJobShopifyTokenExpiry.makeTokenDueAtStart(brandsPosTester)

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertSingleOrderFulfillmentPersisted()
        assertThat(shopifyClient.refreshAccessTokenCalls).containsExactly(SHOPIFY_SALES_CHANNEL_APP)
        val refreshedAccessToken = midJobShopifyTokenExpiry.loadAccessToken(brandsPosTester)
        val passedAccessTokens = shopifyClient.acceptedCalls.map { it.passedAccessToken }
        assertThat(passedAccessTokens.first()).isEqualTo(expiringToken.originalAccessToken)
        assertThat(passedAccessTokens.drop(1)).isNotEmpty().containsOnly(refreshedAccessToken)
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
        assertThat(jobPublisher.takePublishedJobs<PushSingleShopifyBrandOrderFulfillmentJob>()).hasSize(1)

        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                ),
            ),
        )
        publishBrandOrderEventAndProcessJobs(shippedBrandOrder)
        assertThat(jobPublisher.takePublishedJobs<PushSingleShopifyBrandOrderFulfillmentJob>()).hasSize(1)

        val deliveredBrandOrder = shippedBrandOrder.copy(
            state = BrandOrder.State.DELIVERED,
        )
        publishBrandOrderEventAndProcessJobs(deliveredBrandOrder)
        assertThat(jobPublisher.takePublishedJobs<PushSingleShopifyBrandOrderFulfillmentJob>()).hasSize(1)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skip creating shipments for fulfillment orders that are closed after initial check`() {
        createShipmentsAndPullFaireOrders()
        shopifyClient.failOnCreateShopifyFulfillmentDueToFulfillmentAlreadyExists = true
        shopifyClient.createShopifyFulfilmentErrorResult = ApiFailureReason.UNPROCESSABLE_ENTITY

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(
            TestWarningAppender.takeLastMessageContaining("Did not create fulfillment for fulfillment order"),
        ).isNotNull()
        assertSingleOrderFulfillmentFailed()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skip creating shipments for fulfillment orders that are unfulfillable after initial check`() {
        createShipmentsAndPullFaireOrders()
        shopifyClient.failOnCreateShopifyFulfillmentDueToUnfulfillableState = true
        shopifyClient.createShopifyFulfilmentErrorResult = ApiFailureReason.UNPROCESSABLE_ENTITY

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(
            TestWarningAppender.takeLastMessageContaining("Did not create fulfillment for fulfillment order"),
        ).isNotNull()
        assertSingleOrderFulfillmentFailed()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skip creating shipments for fulfillment orders that are already fulfilled`() {
        createShipmentsAndPullFaireOrders()
        shopifyClient.failOnCreateShopifyFulfillmentDueToAlreadyFulfilled = true
        shopifyClient.createShopifyFulfilmentErrorResult = ApiFailureReason.UNPROCESSABLE_ENTITY

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(
            TestWarningAppender.takeLastMessageContaining("Did not create fulfillment for fulfillment order"),
        ).isNotNull()
        assertSingleOrderFulfillmentFailed()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skip creating shipments for fulfillment orders that have no line items left to fulfill`() {
        createShipmentsAndPullFaireOrders()
        shopifyClient.failOnCreateShopifyFulfillmentDueToLineItemsBlank = true
        shopifyClient.createShopifyFulfilmentErrorResult = ApiFailureReason.UNPROCESSABLE_ENTITY

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(
            TestWarningAppender.takeLastMessageContaining("since it has no line items left to fulfill"),
        ).isNotNull()
        assertSingleOrderFulfillmentFailed()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skip creating shipments for fulfillment orders that are not fulfillable`() {
        createShipmentsAndPullFaireOrders()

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

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(
            TestWarningAppender.takeLastMessageContaining("Did not create fulfillment for order"),
        ).isNotNull()
        assertSingleOrderFulfillmentPersisted()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `skip creating shipments for fulfillment orders for which create_fulfillment is not a supported action`() {
        createShipmentsAndPullFaireOrders()

        val updatedFulfillmentOrder = shopifyClient.fulfillmentOrders.values.single().copy(supportedActions = listOf())
        shopifyClient.updateFulfillmentOrder(updatedFulfillmentOrder)

        val jobRun = runPushSingleShopifyBrandOrderFulfillmentJob()
        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        assertThat(
            TestWarningAppender.takeLastMessageContaining("Did not create fulfillment for order"),
        ).isNotNull()
        assertSingleOrderFulfillmentPersisted()
    }

    private fun runPushSingleShopifyBrandOrderFulfillmentJob(
        brandsPosTesterToUse: BrandsPosTester = brandsPosTester,
        orderMatchIdToUse: Id<DbFaireBrandOrderMatch> = orderMatchId,
    ): JobRun {
        return brandsPosTesterToUse.inBrandLinkScope {
            jobHandler.handleInTokenScope(
                PushSingleShopifyBrandOrderFulfillmentJob(brandsPosTester.brandLinkToken!!, orderMatchIdToUse),
            )
        }
    }

    private fun createBrandOrderAndPushToShopify() {
        brandOrder = brandShopifyOrderMatchTestHelper.setUpOrderMatchData(brandsPosTester)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            orderMatchId = dbBrandOrderMatch.id
        }
    }

    private fun createShipmentsAndPullFaireOrders() {
        val shippedBrandOrder = brandOrder.copy(
            state = BrandOrder.State.SHIPPED,
            shipments = listOf(
                InternalShipment(
                    token = "s_shipment1",
                    trackingCode = "12345",
                    provider = "Canada Post",
                ),
            ),
        )
        brandFaireInternalClient.updateOrder(shippedBrandOrder)
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
    }

    private fun publishBrandOrderEventAndProcessJobs(brandOrder: InternalBrandOrder) {
        brandsPosTester.publishFaireOrderEvent(brandOrder)
        // get past jitter
        clock.advance(1, TimeUnit.MINUTES)
        jobPublisher.processDelayedJobs()
    }

    private fun assertSingleOrderFulfillmentFailed() {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.FULFILLMENT_FAILED)
        }
    }

    private fun assertSingleOrderFulfillmentPersisted() {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbBrandOrderMatch = session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
            assertThat(dbBrandOrderMatch.sync_state).isEqualTo(DbFaireBrandOrderMatch.SyncState.FULFILLMENT_PERSISTED)
        }
    }
}
