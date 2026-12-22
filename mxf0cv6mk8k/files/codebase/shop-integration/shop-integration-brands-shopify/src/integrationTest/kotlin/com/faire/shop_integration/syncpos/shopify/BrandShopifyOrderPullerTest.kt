package com.faire.shop_integration.syncpos.shopify

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.encode.Gzip
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.BrandShopifySettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.client.ApiFailureReason.BUSINESS_LOGIC_OTHER
import com.faire.shop_integration.client.ApiFailureReason.NETWORK_ERROR
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.TestBrandOrderMatches
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.PRE_SEND
import com.faire.shop_integration.faire.brand.order_match.TestBrandOrderMatchAdvancer
import com.faire.shop_integration.kinesis.PosEntityEncodedJsonKinesisRecorder.Companion.PosEntity.POS_ORDER
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.BrandOrderMatchConverter
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPushService.Companion.MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.shop_integration.proto.PosEncodedJsonWithoutEntityRecord.UnencodedJsonType.POS_ORDER_LINE_ITEM
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJob
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJobHandler
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosEntityKinesisJsonTestUtils
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class BrandShopifyOrderPullerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var shopifyOrderPullerJobHandler: ShopifyOrderPullerJobHandler

    @Inject
    private lateinit var brandOrderMatchAdvancer: TestBrandOrderMatchAdvancer

    @Inject
    private lateinit var brandOrderMatchConverter: BrandOrderMatchConverter

    @Inject
    private lateinit var posEntityKinesisJsonTestUtils: PosEntityKinesisJsonTestUtils

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var faireProducts: List<Product>
    private lateinit var shopifyProducts: List<ShopifyProduct>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(2, TimeUnit.HOURS)

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )
        faireProducts = testProducts.faireProducts
        shopifyProducts = testProducts.shopifyProducts
        clock.advance(2, TimeUnit.HOURS)
    }

    /**
     * Assert pulls are harmless
     */
    @Test
    fun `pushes and pulls order with all matches`() {
        // Run shopify order puller, should throw no exceptions
        taskRunner.runTask<ShopifyOrderPullerTask>()

        val orderItems = listOf(
            InternalOrderItem(
                token = "oi_default-1",
                productToken = faireProducts[1].token,
                productOptionToken = faireProducts[1].options[0].token,
                quantity = 42,
                brandPriceCents = 420,
                includesTester = true,
                testerPriceCents = 420_00,
            ),
            InternalOrderItem(
                token = "oi_default-2",
                productToken = faireProducts[3].token,
                productOptionToken = faireProducts[3].options[0].token,
                quantity = 420,
                brandPriceCents = 420_00,
            ),
        )
        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
                assertThat(failure_reason).isNull()
                assertThat(failed_at).isNull()
                assertThat(remaining_retries).isEqualTo(0)
                assertThat(pos_order).isNotNull()
            }
        }

        // Run shopify order puller, should throw no exceptions
        taskRunner.runTask<ShopifyOrderPullerTask>()
    }

    @Test
    fun `order matches that stopped at PRE_SEND are matched when downloaded`() {
        val orderToken = createAndPullValidFaireOrder()

        val brandLinkId = brandsPosTester.getBrandLinkId()

        // convert the order
        val convertedOrderMatch = transactor.callPrimary { session ->
            val orderMatch = brandOrderMatchAdvancer.getUniqueFaireBrandOrderMatchByToken(session, orderToken)
            brandOrderMatchConverter.convertBrandOrderMatch(
                session = session,
                dbOrderMatch = orderMatch,
                brandLinkId = brandLinkId,
            )
        }
        val shopifyOrder = convertedOrderMatch!!.shopifyOrder

        // manually move the match to PRE_SEND to simulate a thread failure
        brandOrderMatchAdvancer.advanceOrderMatchTo(
            finalSyncState = PRE_SEND,
            orderToken = orderToken,
            posLinkId = brandsPosTester.posLinkId!!,
        )

        // create the order on the shopify side
        shopifyClient.createOrder(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            order = shopifyOrder,
        )

        // no time
        handleJob()
        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
                assertThat(failure_reason).isNull()
                assertThat(failed_at).isNull()
                assertThat(remaining_retries).isEqualTo(0)
                assertThat(pos_order).isNotNull()
            }
        }
    }

    /**
     * manually set an order match to PRE_SEND
     * run download
     * assert no state change
     * advance clock 5 mins
     * run download
     * assert state change to CREATE_FAILED
     */
    @Test
    fun `order matches that failed at PRE_SEND become CREATE_FAILED after 1 minute`() {
        val orderToken = createAndPullValidFaireOrder()

        val pushTime = clock.currentInstant()

        // manually move the match to PRE_SEND to simulate a thread failure
        brandOrderMatchAdvancer.advanceOrderMatchTo(
            finalSyncState = PRE_SEND,
            orderToken = orderToken,
            posLinkId = brandsPosTester.posLinkId!!,
        )

        val originalOrderMatch = transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(PRE_SEND)
                assertThat(failure_reason).isEqualTo(BUSINESS_LOGIC_OTHER.name)
                assertThat(failed_at).isEqualTo(pushTime)
                assertThat(remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS)
                assertThat(pos_order).isNull()
            }
            orderMatch.toOriginalOrderMatch()
        }

        // create the order on the shopify side
        pullShopifyOrdersAndAssert(originalOrderMatch)
    }

    /**
     * run a failed upload
     * assert CREATE_MAYBE_FAILED state
     * run download
     * assert no state change
     * advance clock 5 mins
     * run download
     * assert state change to CREATE_FAILED
     */
    @Test
    fun `order matches that failed at CREATE_MAYBE_FAILED become CREATE_FAILED after 1 minute`() {
        createAndPullValidFaireOrder()

        // Run shopify order pusher
        val pushTime = clock.currentInstant()
        shopifyClient.createOrderErrorResult = NETWORK_ERROR
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val originalOrderMatch = transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(CREATE_MAYBE_FAILED)
                assertThat(failure_reason).isEqualTo(NETWORK_ERROR.name)
                assertThat(failed_at).isEqualTo(pushTime)
                assertThat(remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS - 1)
                assertThat(pos_order).isNull()
            }
            orderMatch.toOriginalOrderMatch()
        }

        pullShopifyOrdersAndAssert(originalOrderMatch)
    }

    private fun pullShopifyOrdersAndAssert(originalOrderMatch: OriginalOrderMatch) {
        // no time
        handleJob()
        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(originalOrderMatch.syncState)
                assertThat(failure_reason).isEqualTo(originalOrderMatch.failureReason)
                assertThat(failed_at).isEqualTo(originalOrderMatch.failedAt)
                assertThat(remaining_retries).isEqualTo(originalOrderMatch.remainingRetries)
                assertThat(pos_order).isNull()
            }
        }

        // less than 1 minute: since order match doesn't fail unless it's been an entire minute
        clock.advance(50, TimeUnit.SECONDS)
        handleJob()
        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(originalOrderMatch.syncState)
                assertThat(failure_reason).isEqualTo(originalOrderMatch.failureReason)
                assertThat(failed_at).isEqualTo(originalOrderMatch.failedAt)
                assertThat(remaining_retries).isEqualTo(originalOrderMatch.remainingRetries)
                assertThat(pos_order).isNull()
            }
        }

        // more than 1 minute: order match fails if it's been more than a minute since the order originally failed
        // (create_maybe_failed)
        clock.advance(2, TimeUnit.MINUTES)
        handleJob()
        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(SyncState.CREATE_FAILED)
                assertThat(failure_reason).isEqualTo(originalOrderMatch.failureReason)
                assertThat(failed_at).isEqualTo(originalOrderMatch.failedAt)
                assertThat(remaining_retries).isEqualTo(originalOrderMatch.remainingRetries)
                assertThat(pos_order).isNull()
            }
        }
    }

    /**
     * Testing:
     *    order matches that succeeded to upload but report failure are CREATE_MAYBE_FAILED
     *    and become CREATE_PERSISTED on download and persist
     *
     * run a successful upload that returns a failure
     * assert CREATE_MAYBE_FAILED state
     * don't advance clock past 1min!
     * run download
     * assert match
     */
    @Test
    fun `order matches that are CREATE_MAYBE_FAILED become CREATE_PERSISTED on download`() {
        createAndPullValidFaireOrder()

        // Run shopify order pusher
        shopifyClient.createOrderErrorResult = NETWORK_ERROR
        shopifyClient.succeedOnCreateOrUpdateError = true
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val pushTime = clock.currentInstant()
        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(CREATE_MAYBE_FAILED)
                assertThat(brand_link.token).isEqualTo(brandsPosTester.brandLinkToken)
                assertThat(first_synced_to_integration_at).isNull()
                assertThat(last_synced_to_integration_at).isNull()
                assertThat(failure_reason).isEqualTo(NETWORK_ERROR.name)
                assertThat(failed_at).isNotNull()
                assertThat(remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS - 1)
                assertThat(pos_order).isNull()
            }
        }

        // less than 1 minute
        clock.advance(10, TimeUnit.SECONDS)
        handleJob()
        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
                assertThat(brand_link.token).isEqualTo(brandsPosTester.brandLinkToken)
                assertThat(first_synced_to_integration_at).isEqualTo(pushTime)
                assertThat(last_synced_to_integration_at).isEqualTo(pushTime)
                assertThat(failure_reason).isNull()
                assertThat(failed_at).isNull()
                assertThat(remaining_retries).isEqualTo(0)
                assertThat(pos_order).isNotNull()
                assertThat(pos_order!!.pos_link_id).isEqualTo(brandsPosTester.posLinkId)
            }
        }
    }

    /**
     * Testing:
     *    order matches that succeeded to upload but fail to persist are CREATE_SUCCEEDED
     *    and become CREATE_PERSISTED on download and persist
     */
    @Test
    fun `order matches that are CREATE_SUCCEEDED become CREATE_PERSISTED on download`() {
        val orderItems = listOf(
            InternalOrderItem(
                token = "oi_default-1",
                productToken = faireProducts[1].token,
                productOptionToken = faireProducts[1].options[0].token,
                quantity = 42,
                brandPriceCents = 420,
            ),
        )
        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Throw error after successful push to Shopify so we stay in sync state CREATE_MAYBE_FAILED
        shopifyClient.createOrderErrorResult = NETWORK_ERROR
        shopifyClient.succeedOnCreateOrUpdateError = true
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            with(orderMatch) {
                assertThat(pos_order).isNull()
                assertThat(sync_state).isEqualTo(CREATE_MAYBE_FAILED)
            }
            // Manually set sync state of CREATE_SUCCEEDED
            orderMatch.syncStateManager.createSucceeded(clock.currentInstant())
        }

        transactor.callPrimary { session ->
            with(TestBrandOrderMatches.getSingleOrderMatch(session)) {
                assertThat(pos_order).isNull()
                assertThat(sync_state).isEqualTo(SyncState.CREATE_SUCCEEDED)
            }
        }

        // The order is successfully pulled from Shopify so we set the match to CREATE_PERSISTED
        clock.advance(10, TimeUnit.SECONDS)
        taskRunner.runTask<ShopifyOrderPullerTask>()
        transactor.callPrimary { session ->
            with(TestBrandOrderMatches.getSingleOrderMatch(session)) {
                assertThat(pos_order).isNotNull()
                assertThat(sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
            }
        }
    }

    /**
     * Assert the cycle works with upload/download and 5 min clock advancement
     */
    @Test
    fun `order uploading is only tried max of 5 times`() {
        val orderItems = listOf(
            InternalOrderItem(
                token = "oi_default-1",
                productToken = faireProducts[1].token,
                productOptionToken = faireProducts[1].options[0].token,
                quantity = 42,
                brandPriceCents = 420,
            ),
        )
        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        var uploadTime = clock.currentInstant()
        // For first 5 attempts, it should retry uploading on failures.
        for (i in 1..5) {
            clock.advance(1, TimeUnit.HOURS)
            uploadTime = clock.currentInstant()
            shopifyClient.createOrderErrorResult = ApiFailureReason.INTERNAL_SERVER_ERROR
            taskRunner.runTask<ShopifyBrandOrderPusherTask>()

            transactor.callPrimary { session ->
                val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
                with(orderMatch) {
                    assertThat(sync_state).isEqualTo(CREATE_MAYBE_FAILED)
                    assertThat(failure_reason).isEqualTo(ApiFailureReason.INTERNAL_SERVER_ERROR.name)
                    assertThat(remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS - i)
                    assertThat(failed_at).isEqualTo(uploadTime)
                    assertThat(pos_order).isNull()
                }
            }

            // more than 1 minute
            clock.advance(5, TimeUnit.MINUTES)
            taskRunner.runTask<ShopifyOrderPullerTask>()
        }

        // shouldn't even try uploading after first 5 failures
        for (i in 6..8) {
            shopifyClient.createOrderErrorResult = null
            shopifyClient.throwOnCreateOrder = true
            taskRunner.runTask<ShopifyBrandOrderPusherTask>()
            transactor.callPrimary { session ->
                val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
                with(orderMatch) {
                    // failure reason from 5th attempt
                    assertThat(sync_state).isEqualTo(SyncState.CREATE_FAILED)
                    assertThat(failure_reason).isEqualTo(ApiFailureReason.INTERNAL_SERVER_ERROR.name)
                    assertThat(remaining_retries).isEqualTo(0)
                    assertThat(failed_at).isEqualTo(uploadTime) // the last upload time that was actually attempted
                    assertThat(pos_order).isNull()
                }
            }

            // more than 1 minute
            clock.advance(5, TimeUnit.MINUTES)
            taskRunner.runTask<ShopifyOrderPullerTask>()
        }
    }

    @Test
    fun `pushing and pulling orders with order_name set to FAIRE_BRAND_ORDER_TOKEN`() {
        setOrderNameSetting(BrandShopifySettings.OrderNameType.FAIRE_BRAND_ORDER_TOKEN)
        brandsPosTester.toggleAutomaticSkuMatching(true)

        val orderItems = listOf(
            InternalOrderItem(
                token = "oi_default-1",
                productToken = faireProducts[1].token,
                productOptionToken = faireProducts[1].options[0].token,
                quantity = 42,
                brandPriceCents = 420,
            ),
        )
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        val faireOrderToken = order.token!!.toToken<BRAND_ORDER>()
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            with(TestBrandOrderMatches.getSingleOrderMatch(session)) {
                assertThat(brand_order.token).isEqualTo(faireOrderToken)
            }
        }

        clock.advance(10, TimeUnit.SECONDS)
        taskRunner.runTask<ShopifyOrderPullerTask>()
        transactor.callPrimary { session ->
            with(TestBrandOrderMatches.getSingleOrderMatch(session)) {
                assertThat(brand_order.token).isEqualTo(faireOrderToken)

                // order name should be same as brand order token
                val record = posEntityKinesisJsonTestUtils.getRecordsForEntityType(POS_ORDER)
                    .first { it.posEntityId == pos_order!!.id.toString() }
                val shopifyOrder = gson.fromJson<ShopifyOrder>(Gzip.decodeFromBase64String(record.encodedJson!!))
                assertThat(shopifyOrder.name).isEqualTo("#${faireOrderToken.forCustomer()}")
            }
        }
    }

    @Test
    fun `pushing and pulling orders with order_name set to SHOPIFY_ORDER_NUMBER`() {
        setOrderNameSetting(BrandShopifySettings.OrderNameType.SHOPIFY_ORDER_NUMBER)

        val orderItems = listOf(
            InternalOrderItem(
                token = "oi_default-1",
                productToken = faireProducts[1].token,
                productOptionToken = faireProducts[1].options[0].token,
                quantity = 42,
                brandPriceCents = 420,
            ),
        )
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        val faireOrderToken = order.token!!.toToken<BRAND_ORDER>()
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            with(TestBrandOrderMatches.getSingleOrderMatch(session)) {
                assertThat(brand_order.token).isEqualTo(faireOrderToken)
            }
        }

        clock.advance(10, TimeUnit.SECONDS)
        taskRunner.runTask<ShopifyOrderPullerTask>()
        transactor.callPrimary { session ->
            with(TestBrandOrderMatches.getSingleOrderMatch(session)) {
                assertThat(brand_order.token).isEqualTo(faireOrderToken)

                // order number should be generated by shopify
                val record = posEntityKinesisJsonTestUtils.getRecordsForEntityType(POS_ORDER)
                    .first { it.posEntityId == pos_order!!.id.toString() }
                val shopifyOrder = gson.fromJson<ShopifyOrder>(Gzip.decodeFromBase64String(record.encodedJson!!))
                assertThat(shopifyOrder.name).isEqualTo("#1")
            }
        }
    }

    @Test
    fun `pulling orders write line items on Kinesis`() {
        setOrderNameSetting(BrandShopifySettings.OrderNameType.FAIRE_BRAND_ORDER_TOKEN)
        brandsPosTester.toggleAutomaticSkuMatching(true)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        token = "oi_default-1",
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(posEntityKinesisJsonTestUtils.getRecordsWithoutEntity(POS_ORDER_LINE_ITEM)).hasSize(1)

        clock.advance(10, TimeUnit.SECONDS)
        taskRunner.runTask<ShopifyOrderPullerTask>()

        // No other line items are written to Kinesis, since there is no update
        assertThat(posEntityKinesisJsonTestUtils.getRecordsWithoutEntity(POS_ORDER_LINE_ITEM)).hasSize(1)
    }

    private fun createAndPullValidFaireOrder(): String {
        val orderItems = listOf(
            InternalOrderItem(
                token = "oi_default-1",
                productToken = faireProducts[1].token,
                productOptionToken = faireProducts[1].options[0].token,
                quantity = 42,
                brandPriceCents = 420,
            ),
        )
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = orderItems,
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        return order.token!!
    }

    private fun handleJob() {
        shopifyOrderPullerJobHandler.handle(ShopifyOrderPullerJob(brandsPosTester.posLinkToken!!))
    }

    private fun setOrderNameSetting(orderName: BrandShopifySettings.OrderNameType) {
        val settings = brandsPosTester.getBrandSettings()
        val updatedShopifySettings = settings.shopify_settings!!.copy(order_name = orderName)
        val updatedSettings = settings.copy(shopify_settings = updatedShopifySettings)
        brandsPosTester.updateBrandSettings(RetailerPosUpdateBrandSettingsRequest(updatedSettings))
    }
}

private data class OriginalOrderMatch(
    val syncState: SyncState,
    val failureReason: String?,
    val failedAt: Instant?,
    val remainingRetries: Int,
)

private fun DbFaireBrandOrderMatch.toOriginalOrderMatch(): OriginalOrderMatch {
    return OriginalOrderMatch(
        syncState = sync_state,
        failureReason = failure_reason,
        failedAt = failed_at,
        remainingRetries = remaining_retries,
    )
}
