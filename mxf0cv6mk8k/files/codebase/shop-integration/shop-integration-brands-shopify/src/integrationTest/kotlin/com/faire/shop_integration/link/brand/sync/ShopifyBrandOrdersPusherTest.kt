package com.faire.shop_integration.link.brand.sync

import com.faire.brand.crm.CoreCrmSetting
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.email.EmailAddress
import com.faire.core.encode.Gzip
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.email_relayer.CreationEventType.BRAND_ORDER_CREATION
import com.faire.email_relayer.CreationEventType.KLAVIYO_CONTACT_SYNC
import com.faire.email_relayer.FakeEmailRelayerAliasService
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.load
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyCustomer
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.authentication.ExternalServices.SHOPIFY_SALES_CHANNEL_APP
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.converters.ConversionConstants
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbShopifyCustomerMatchTable
import com.faire.shop_integration.faire.brand.TestBrandOrderMatches
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.kinesis.PosEntityEncodedJsonKinesisRecorder.Companion.PosEntity.POS_ORDER
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPushService.Companion.MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherConfig
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherJob
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIterator
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIteratorTestHelper
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.LinkCapability.CUSTOMER_PULL
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.syncjobs.configs.DbSyncConfigTable
import com.faire.syncjobs.configs.SyncConfig
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager.Companion.MIN_LAG_INTERVAL
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosEntityKinesisJsonTestUtils
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.MidJobShopifyTokenExpiry
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

private const val DEFAULT_EMAIL = "test@test.com"
private const val MIXED_CASE_EMAIL = "Test@Test.com"
private const val EXPIRED_ACCESS_TOKEN = "expired-access-token"
private const val REVOKED_REFRESH_TOKEN = "revoked-refresh-token"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class ShopifyBrandOrdersPusherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var posEntityKinesisJsonTestUtils: PosEntityKinesisJsonTestUtils

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var timestampIteratorTestHelper: TimestampIteratorTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var emailRelayerAliasService: FakeEmailRelayerAliasService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var midJobShopifyTokenExpiry: MidJobShopifyTokenExpiry

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var faireProducts: List<Product>
    private lateinit var shopifyProducts: List<ShopifyProduct>

    private val shopifyStoreId = "fake-shopify-id"

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()

        clock.advance(1, TimeUnit.HOURS)

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 1,
        )
        val unmatchedProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)

        faireProducts = testProducts.faireProducts + unmatchedProduct
        shopifyProducts = testProducts.shopifyProducts

        emailRelayerAliasService.reset()
        settingsMutator.writeSingleValue(CoreCrmSetting.ENABLE_KLAVIYO_RELAY_CONTACTS_261030, false)
    }

    @Test
    fun `pushes orders with all matches`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                        includesTester = true,
                        testerPriceCents = 420_00,
                    ),
                    InternalOrderItem(
                        productToken = faireProducts[3].token,
                        productOptionToken = faireProducts[3].options[0].token,
                        quantity = 420,
                        brandPriceCents = 420_00,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimary { session ->
            with(TestBrandOrderMatches.getAllOrderMatches(session).single()) {
                assertThat(sync_state).isEqualTo(SyncState.START)
                assertThat(failure_reason).isNull()
                assertThat(failed_at).isNull()
                assertThat(remaining_retries).isEqualTo(5)
                assertThat(brand_order.token.id).isEqualTo(faireOrder.token)
                assertThat(pos_order).isNull()
            }
        }

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            assertThat(orderMatch.sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
            assertThat(orderMatch.failure_reason).isNull()
            assertThat(orderMatch.failed_at).isNull()
            assertThat(orderMatch.remaining_retries).isEqualTo(0)
            assertThat(orderMatch.pos_order).isNotNull()
            // three items: Two from "oi_default-1" because of includesTester and one from "oi_default-2"
            assertThat(orderMatch.pos_order!!.items).hasSize(3)

            val itemNames = orderMatch.pos_order!!.items.map { it.product_name }
            assertThat(itemNames).containsExactlyInAnyOrder(
                "Shopify Product 1",
                "Tester - Shopify Product 1",
                "Shopify Product 3",
            )

            val quantities = orderMatch.pos_order!!.items.map { it.quantity }
            assertThat(quantities).containsExactlyInAnyOrder(
                42.0,
                420.0,
                1.0, // from includes tester
            )

            val deletedItems = orderMatch.pos_order!!.items.filter { it.deleted }
            assertThat(deletedItems).isEmpty()
        }

        // fulfillment tag is not included when the brand is not FBF enrolled
        val pushedTags = shopifyClient.orders.values.single().tags.orEmpty()
        assertThat(pushedTags).doesNotContain(ConversionConstants.FULFILLMENT_TAG_FULFILLED_BY_FAIRE)
        assertThat(pushedTags).doesNotContain(ConversionConstants.FULFILLMENT_TAG_SELF_FULFILLED)
    }

    @Test
    fun `pushes fulfillment tag when brand is FBF enrolled`() {
        val brandEvent = eventBus.listPublishedEvents<BrandEvent>()
            .last { it.token == brandsPosTester.brandToken }
        eventBus.simulatePublish(
            brandEvent.copy(
                version = brandEvent.version + 1,
                fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
            ),
        )

        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 1,
                        brandPriceCents = 100,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                // FAIRE indicates the order is fulfilled by Faire (FBF)
                fulfilledBy = BrandOrder.FulfilledBy.FAIRE,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val pushedTags = shopifyClient.orders.values.single().tags.orEmpty()
        assertThat(pushedTags).contains(ConversionConstants.FULFILLMENT_TAG_FULFILLED_BY_FAIRE)
        assertThat(pushedTags).doesNotContain(ConversionConstants.FULFILLMENT_TAG_SELF_FULFILLED)
    }

    // TODO: design a mechanism to stop retrying unless something changes in the faire order
    @Test
    fun `doesn't push orders with negative total price but keep retrying`() {
        val startDay = clock.currentInstant()
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = -420_00,
                    ),
                    InternalOrderItem(
                        productToken = faireProducts[3].token,
                        productOptionToken = faireProducts[3].options[0].token,
                        quantity = 42,
                        brandPriceCents = -420_00,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        clock.advance(2, TimeUnit.HOURS)
        val pushTime1 = clock.currentInstant()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(TestErrorAppender.removeMessagesContaining("Total price after discounts must be non-negative")).isTrue()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            assertThat(orderMatch.sync_state).isEqualTo(SyncState.NOT_READY_FOR_CREATE)
            assertThat(orderMatch.remaining_retries).isEqualTo(5) // don't decrement retries
            assertThat(orderMatch.failed_at).isEqualTo(pushTime1)
            assertThat(orderMatch.failure_reason).isNull()
            assertThat(orderMatch.failure_message).contains("Total price must be non-negative")

            // TODO: failed order shouldn't be included in the next retry
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, brandsPosTester.posLinkToken!!)!!
            val ordersToBeSyncedNext = FaireBrandOrderMatchQueries.listOrderMatchesForAutoPush(
                session = session,
                brandLinkId = dbBrandLink.id,
                processingAtDateThreshold = startDay,
            )
            assertThat(ordersToBeSyncedNext.single().brand_order.token.id).isEqualTo(faireOrder.token)
        }

        clock.advance(1, TimeUnit.HOURS)
        val pushTime2 = clock.currentInstant()
        // Run shopify order pusher again
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(TestErrorAppender.removeMessagesContaining("Total price after discounts must be non-negative")).isTrue()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            assertThat(orderMatch.sync_state).isEqualTo(SyncState.NOT_READY_FOR_CREATE)
            assertThat(orderMatch.remaining_retries).isEqualTo(5) // don't decrement retries
            assertThat(orderMatch.failed_at).isEqualTo(pushTime2)
            assertThat(orderMatch.failure_reason).isNull()
            assertThat(orderMatch.failure_message).contains("Total price must be non-negative")

            // TODO: failed order shouldn't be included in the next retry
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, brandsPosTester.posLinkToken!!)!!
            val ordersToBeSyncedNext = FaireBrandOrderMatchQueries.listOrderMatchesForAutoPush(
                session = session,
                brandLinkId = dbBrandLink.id,
                processingAtDateThreshold = startDay,
            )
            assertThat(ordersToBeSyncedNext.single().brand_order.token.id).isEqualTo(faireOrder.token)
        }
    }

    @Test
    fun `doesn't push orders when global setting is disabled`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `doesn't push orders when the brand has push_orders setting disabled`() {
        brandsPosTester.togglePushOrderSetting(false)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
            ),
        )
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `doesn't push orders made between unlinking and relinking for sales channel`() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)

        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
        val brandToken = brandsPosTester.brandToken

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        brandsPosTester.togglePushOrderSetting(true)

        brandsPosTester.unlinkShopifySalesChannel()

        clock.advance(1, TimeUnit.DAYS)

        brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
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

        clock.advance(1, TimeUnit.DAYS)

        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = shopifyStoreId,
        )

        assertThat(brandsPosTester.getBrandSettings().push_orders).isTrue()

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runFaireBrandPullTasks()
        assertThat(shopifyClient.orders).isEmpty()

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `records failures in orders match table`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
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

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher with error that includes HTTP body
        clock.advance(2, TimeUnit.HOURS)
        shopifyClient.createOrderErrorResult = ApiFailureReason.RATE_LIMITED
        shopifyClient.createOrderErrorHttpBody = """{"errors":{"rate_limit":"Too many requests"}}"""
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            assertThat(orderMatch.sync_state).isEqualTo(SyncState.CREATE_MAYBE_FAILED)
            assertThat(orderMatch.failure_reason).isEqualTo(ApiFailureReason.RATE_LIMITED.name)
            assertThat(orderMatch.failed_at).isNotNull()
            assertThat(orderMatch.remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS - 1)
            assertThat(orderMatch.pos_order).isNull()
            assertThat(orderMatch.failure_message).contains("""{"errors":{"rate_limit":"Too many requests"}}""")
        }
    }

    @Test
    fun `records a token refresh failure in orders match table instead of leaving the order in PRE_SEND`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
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

        brandsPosTester.toggleAutomaticSkuMatching(true)

        clock.advance(2, TimeUnit.HOURS)
        transactor.callPrimary { session ->
            val dbPosLink = session.load(brandsPosTester.posLinkId!!)
            dbPosLink.updatePosAccessToken(
                accessToken = EXPIRED_ACCESS_TOKEN,
                expiresAt = clock.currentInstant().minus(1, ChronoUnit.HOURS),
            )
            dbPosLink.updatePosRefreshToken(
                refreshToken = REVOKED_REFRESH_TOKEN,
                expiresAt = clock.currentInstant().plus(90, ChronoUnit.DAYS),
            )
            session.save(dbPosLink)
        }
        shopifyClient.revokeRefreshToken(REVOKED_REFRESH_TOKEN)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            assertThat(orderMatch.sync_state).isEqualTo(SyncState.CREATE_MAYBE_FAILED)
            assertThat(orderMatch.failure_reason).isEqualTo(ApiFailureReason.TOKEN_REFRESH_FAILED.name)
            assertThat(orderMatch.failure_message).contains("provider rejected the refresh")
            assertThat(orderMatch.failed_at).isNotNull()
            assertThat(orderMatch.remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS - 1)
            assertThat(orderMatch.pos_order).isNull()
        }
        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `token that becomes due after the first order is refreshed once and sent for every later order`() {
        val expiringToken = pushThreeOrdersWithTokenDueAfterFirstOrder()

        assertThat(shopifyClient.orders).hasSize(3)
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
    fun `orders pushed after a mid-job token refresh pass the refreshed pair from the brand link scope`() {
        val expiringToken = pushThreeOrdersWithTokenDueAfterFirstOrder()

        assertThat(shopifyClient.orders).hasSize(3)
        assertThat(shopifyClient.refreshAccessTokenCalls).containsExactly(SHOPIFY_SALES_CHANNEL_APP)
        val refreshedAccessToken = midJobShopifyTokenExpiry.loadAccessToken(brandsPosTester)
        val passedAccessTokens = shopifyClient.acceptedCalls.map { it.passedAccessToken }
        assertThat(passedAccessTokens).containsExactly(
            expiringToken.originalAccessToken,
            expiringToken.originalAccessToken,
            refreshedAccessToken,
        )
    }

    @Test
    fun `orders failed to upload get uploaded the next time`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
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

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        clock.advance(2, TimeUnit.HOURS)
        shopifyClient.createOrderErrorResult = ApiFailureReason.NETWORK_ERROR
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            assertThat(orderMatch.sync_state).isEqualTo(SyncState.CREATE_MAYBE_FAILED)
            assertThat(orderMatch.failure_reason).isEqualTo(ApiFailureReason.NETWORK_ERROR.name)
            assertThat(orderMatch.failed_at).isNotNull()
            assertThat(orderMatch.remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS - 1)
            assertThat(orderMatch.pos_order).isNull()

            simulateOrderPullCreateFailed(session, orderMatch)
        }

        clock.advance(1, TimeUnit.HOURS)

        // Retry upload
        shopifyClient.createOrderErrorResult = null
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        transactor.callPrimary { session ->
            val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
            assertThat(orderMatch.sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
            assertThat(orderMatch.failure_reason).isNull()
            assertThat(orderMatch.failed_at).isNull()
            assertThat(orderMatch.remaining_retries).isEqualTo(0)
            assertThat(orderMatch.pos_order).isNotNull()
            assertThat(orderMatch.pos_order!!.items).hasSize(1)

            val itemNames = orderMatch.pos_order!!.items.map { it.product_name }
            assertThat(itemNames).containsExactly("Shopify Product 1")
        }
    }

    @Test
    fun `order uploading is only tried max of 5 times`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(2, TimeUnit.HOURS)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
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
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // For first 5 attempts, it should retry uploading on failures.
        for (i in 1..5) {
            shopifyClient.createOrderErrorResult = ApiFailureReason.INTERNAL_SERVER_ERROR
            clock.advance(2, TimeUnit.HOURS)
            taskRunner.runTask<ShopifyBrandOrderPusherTask>()

            transactor.callPrimary { session ->
                val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
                assertThat(orderMatch.sync_state).isEqualTo(SyncState.CREATE_MAYBE_FAILED)
                assertThat(orderMatch.failure_reason).isEqualTo(ApiFailureReason.INTERNAL_SERVER_ERROR.name)
                assertThat(orderMatch.remaining_retries).isEqualTo(MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS - i)

                simulateOrderPullCreateFailed(session, orderMatch)
            }
        }

        // shouldn't even try uploading after first 5 failures
        for (i in 6..8) {
            shopifyClient.createOrderErrorResult = null
            shopifyClient.throwOnCreateOrder = true
            clock.advance(2, TimeUnit.HOURS)
            taskRunner.runTask<ShopifyBrandOrderPusherTask>()
            transactor.callPrimary { session ->
                val orderMatch = TestBrandOrderMatches.getSingleOrderMatch(session)
                // failure reason from 5th attempt
                assertThat(orderMatch.sync_state).isEqualTo(SyncState.CREATE_FAILED)
                assertThat(orderMatch.failure_reason).isEqualTo(ApiFailureReason.INTERNAL_SERVER_ERROR.name)
                assertThat(orderMatch.remaining_retries).isEqualTo(0)
            }
        }
    }

    @Test
    fun `orders accepted after the order push setting is ON are pushed, regardless of their current state`() {
        brandsPosTester.togglePushOrderSetting(true)
        brandsPosTester.toggleAutomaticSkuMatching(true)
        clock.advance(1, TimeUnit.MINUTES)

        val unprocessedStates = setOf(
            BrandOrder.State.NEW,
            BrandOrder.State.CANCELED,
            BrandOrder.State.BRAND_CONTACTED,
        )
        val excludeStates = listOf(
            BrandOrder.State.PROCESSING,
            BrandOrder.State.WAITING_ON_REVIEW,
            BrandOrder.State.PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION,
        )
        for (orderState in BrandOrder.State.entries - excludeStates) {
            clock.advance(1, TimeUnit.DAYS)

            val processingAt = if (orderState in unprocessedStates) {
                null
            } else {
                clock.currentInstant().toEpochMilli()
            }

            val orderId = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productToken = faireProducts[1].token,
                            productOptionToken = faireProducts[1].options[0].token,
                            quantity = 42,
                            brandPriceCents = 420,
                        ),
                    ),
                    processingAt = processingAt,
                    state = orderState,
                ),
            ).token!!
            brandsPosTester.runFaireBrandPullTasks()
            taskRunner.runTask<ShopifyBrandOrderPusherTask>()

            val shopifyOrder = shopifyClient.orders.values.singleOrNull {
                it.name!!.contains(orderId.substring(3, orderId.length), ignoreCase = true)
            }
            if (orderState in unprocessedStates) {
                assertThat(shopifyOrder).isNull()
            } else {
                assertThat(shopifyOrder).isNotNull()
            }
        }
    }

    @Test
    fun `orders accepted by the brand when the order push setting is OFF are not pushed`() {
        brandsPosTester.togglePushOrderSetting(false)

        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentInstant().toEpochMilli(),
            ),
        )

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `orders can be pushed with an ignored match`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        val faireProduct = faireProducts.first()
        val orderItem = InternalOrderItem(
            productName = faireProduct.name,
            productOptionName = faireProduct.options[0].name,
            productToken = faireProduct.token,
            productOptionToken = faireProduct.options[0].token,
            quantity = 6L,
            brandPriceCents = 25_00L,
        )
        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(orderItem),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentInstant().toEpochMilli(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        brandsPosTester.matchSingle(
            productOptionToken = orderItem.productOptionToken!!.toToken(),
            externalOptionId = null,
            matchStatus = ManualMatchStatus.IGNORED,
        )

        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertOrderMatchCreatePersisted()

        with(shopifyClient.orders.values.single().lineItems.single()) {
            assertThat(title).isEqualTo(faireProduct.name)
            assertThat(variantTitle).isEqualTo(faireProduct.options.single().name)
            assertThat(productId).isNull()
            assertThat(variantId).isNull()
        }
    }

    @Test
    fun `orders can be pushed when a product option match is DELETED_FROM_FAIRE`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        val faireProduct = faireProducts.first()
        val orderItem = InternalOrderItem(
            productToken = faireProduct.token,
            productName = faireProduct.name,
            productOptionToken = faireProduct.options[0].token,
            productOptionName = faireProduct.options[0].name,
            quantity = 6L,
            brandPriceCents = 25_00L,
        )
        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(orderItem),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentInstant().toEpochMilli(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticProductMatching(true)

        val brandLinkId = brandsPosTester.getBrandLinkId()

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val dbProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandLinkId,
                faireProduct.options.first().token!!.toToken(),
            )

            with(dbProductOptionMatch) {
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.DELETED_FROM_FAIRE)
            }
        }

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertOrderMatchCreatePersisted()

        with(shopifyClient.orders.values.single().lineItems.single()) {
            assertThat(title).isEqualTo(faireProduct.name)
            assertThat(variantTitle).isEqualTo(faireProduct.options[0].name)
        }
    }

    @Test
    fun `orders can be pushed when a product option match is DELETED`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        val faireProduct = faireProducts.first()
        val orderItem = InternalOrderItem(
            productToken = faireProduct.token,
            productName = faireProduct.name,
            productOptionToken = faireProduct.options[0].token,
            productOptionName = faireProduct.options[0].name,
            quantity = 6L,
            brandPriceCents = 25_00L,
        )
        brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(orderItem),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentInstant().toEpochMilli(),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        val brandLinkId = brandsPosTester.getBrandLinkId()

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimary { session ->
            val dbProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandLinkId,
                faireProduct.options.first().token!!.toToken(),
            )

            dbProductOptionMatch.pos_product_option!!.delete()
            dbProductOptionMatch.recomputeMatchStatus()

            with(dbProductOptionMatch) {
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.DELETED)
            }
        }

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertOrderMatchCreatePersisted()

        with(shopifyClient.orders.values.single().lineItems.single()) {
            assertThat(title).isEqualTo(faireProduct.name)
            assertThat(variantTitle).isEqualTo(faireProduct.options[0].name)
        }
    }

    @Test
    fun `pushes orders with manual push even when auto push setting is turned off`() {
        // global setting = true
        brandsPosTester.togglePushOrderSetting(false) // brand setting = false
        clock.advance(1, TimeUnit.MINUTES)

        // Create order with all items matching
        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireProducts[1].options[0].token,
                        productToken = faireProducts[1].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Shopify order pusher shouldn't push order.
        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        assertThat(shopifyClient.orders).isEmpty()

        // Request manual sync
        brandsPosTester.requestManualSync(faireOrder.token!!)

        // Try sync again; it should get pushed now due to manual push request
        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        val expectedOrderName = faireOrder.token!!.toToken<BRAND_ORDER>().forCustomer()
        assertThat(shopifyClient.orders.values.map { it.name }).containsExactly("#$expectedOrderName")
    }

    @Test
    fun `reuses shopify user for a given retailer`() {
        // global setting = true
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
        val retailer1 = "r_retailer1"
        val retailer2 = "r_retailer2"
        val orderToken1 = createFakeOrder(retailer1)
        val orderToken2 = createFakeOrder(retailer1)
        val orderToken3 = createFakeOrder(retailer2)

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        clock.advance(1, TimeUnit.HOURS)

        // Run shopify order pusher
        clock.advance(2, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(shopifyClient.customers).hasSize(2)
        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken1) }?.customer?.id)
            .isEqualTo(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken2) }?.customer?.id)
        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken1) }?.customer?.id)
            .isNotEqualTo(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken3) }?.customer?.id)
    }

    @Test
    fun `reuses shopify user across multiple syncs`() {
        // global setting = true
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
        val retailer1 = "r_retailer1"
        val retailer2 = "r_retailer2"
        val orderToken1 = createFakeOrder(retailer1)

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        clock.advance(2, TimeUnit.HOURS)

        val orderToken2 = createFakeOrder(retailer1)
        val orderToken3 = createFakeOrder(retailer2)

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(shopifyClient.customers).hasSize(2)
        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken1) }?.customer?.id)
            .isEqualTo(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken2) }?.customer?.id)
        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken1) }?.customer?.id)
            .isNotEqualTo(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken3) }?.customer?.id)
    }

    @Test
    fun `handles deleted shopify user across multiple syncs`() {
        // global setting = true
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(2, TimeUnit.HOURS)
        val retailer1 = "r_retailer1"
        val orderToken1 = createFakeOrder(retailer1)

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        clock.advance(2, TimeUnit.HOURS)

        val originalId = shopifyClient.customers.keys.first()
        shopifyClient.customers.remove(originalId)

        val orderToken2 = createFakeOrder(retailer1)

        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        clock.advance(2, TimeUnit.HOURS)

        val newId = shopifyClient.customers.keys.first()
        assertThat(newId).isNotEqualTo(originalId)

        val orderToken3 = createFakeOrder(retailer1)

        clock.advance(1, TimeUnit.HOURS)

        brandsPosTester.runFaireBrandPullTasks()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken1) }?.customer?.id)
            .isEqualTo(originalId)
        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken2) }?.customer?.id)
            .isEqualTo(newId)
        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(orderToken3) }?.customer?.id)
            .isEqualTo(newId)
    }

    @Test
    fun `only pushes orders once every 'jobRunInterval' minutes, and iterates forward correctly`() {
        brandsPosTester.togglePushOrderSetting(true)

        clock.advance(2, TimeUnit.HOURS)
        val run1Time = clock.currentInstant()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        with(getTimestampIterator()!!) {
            assertThat(nextMinTime).isEqualTo(run1Time.minus(MIN_LAG_INTERVAL))
            assertThat(setAt).isEqualTo(run1Time)
        }

        val shopifyBrandOrderPusherJobRunInterval = Duration.of(
            getJobRunIntervalSeconds(syncConfig = ShopifyBrandOrderPusherConfig),
            ChronoUnit.SECONDS,
        )
        clock.advance(shopifyBrandOrderPusherJobRunInterval.minus(1, ChronoUnit.SECONDS).toMillis())
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        with(getTimestampIterator()!!) {
            assertThat(nextMinTime).isEqualTo(run1Time.minus(MIN_LAG_INTERVAL))
            assertThat(setAt).isEqualTo(run1Time) // the job was not run since the interval isn't long enough
        }

        clock.advance(2, TimeUnit.HOURS)
        val run3Time = clock.currentInstant()
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        with(getTimestampIterator()!!) {
            assertThat(nextMinTime).isEqualTo(run3Time.minus(MIN_LAG_INTERVAL))
            assertThat(setAt).isEqualTo(run3Time)
        }
    }

    private fun getJobRunIntervalSeconds(syncConfig: SyncConfig): Long {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbSyncConfigTable) { config ->
                addEq(config.uniqueIdentifierName, syncConfig.uniqueIdentifierName)
                project(config.jobRunIntervalSeconds)
            }.uniqueResult()!!
        }
    }

    @Test
    fun `manually enqueued jobs are cancelled when unlinking`() {
        // global setting = true
        brandsPosTester.togglePushOrderSetting(false)
        brandsPosTester.toggleAutomaticSkuMatching(true)

        clock.advance(1, TimeUnit.HOURS)

        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandToken = brandsPosTester.brandToken)
        val faireProductOption = faireProduct.options.single()
        shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = faireProductOption.brandCode,
                    ),
                ),
            ),
        )

        val order = InternalBrandOrder(
            state = BrandOrder.State.PROCESSING,
            processingAt = clock.currentTimeMillis(),
            items = listOf(
                InternalOrderItem(
                    productToken = faireProduct.token,
                    productOptionToken = faireProduct.options[0].token,
                    quantity = 1L,
                    brandPriceCents = 10_00L,
                ),
            ),
        )
        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(order)

        clock.advance(1, TimeUnit.HOURS)

        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.requestManualSync(faireOrder.token!!)
        val posLinkId = brandsPosTester.posLinkId!!

        transactor.callPrimary { session ->
            with(FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(session, posLinkId, faireOrder.token!!.toToken())!!) {
                assertThat(manual_push_requested_at).isEqualTo(clock.currentInstant())
                assertThat(remaining_retries).isGreaterThan(0)
            }
        }

        brandsPosTester.unlinkPos()

        transactor.callPrimary { session ->
            with(FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(session, posLinkId, faireOrder.token!!.toToken())!!) {
                assertThat(manual_push_requested_at).isNull()
                assertThat(remaining_retries).isEqualTo(0)
            }
        }

        clock.advance(1, TimeUnit.HOURS)
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `manually pushed orders are always pushed as REGULAR orders`() {
        brandsPosTester.togglePushOrderSetting(false)
        brandsPosTester.toggleAutomaticSkuMatching(true)
        clock.advance(1, TimeUnit.HOURS)

        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()
        val order = InternalBrandOrder(
            state = BrandOrder.State.PROCESSING,
            processingAt = clock.currentTimeMillis(),
            items = listOf(
                InternalOrderItem(
                    productToken = faireProduct.token,
                    productOptionToken = faireProduct.options[0].token,
                    quantity = 1L,
                    brandPriceCents = 10_00L,
                ),
            ),
        )
        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(order)

        clock.advance(1, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.requestManualSync(faireOrder.token!!)

        transactor.callPrimary { session ->
            val matchesForManualSync = FaireBrandOrderMatchQueries.listOrderMatchesForManualPush(
                session,
                brandsPosTester.getBrandLinkId(),
            )
            with(matchesForManualSync.single()) {
                assertThat(manual_push_requested_at).isEqualTo(clock.currentInstant())
                assertThat(remaining_retries).isGreaterThan(0)
            }
        }

        assertThat(shopifyClient.orders).isEmpty()
        assertThat(shopifyClient.draftOrders).isEmpty()

        clock.advance(1, TimeUnit.HOURS)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        val posLinkId = brandsPosTester.posLinkId!!
        transactor.callPrimary { session ->
            with(FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(session, posLinkId, faireOrder.token!!.toToken())!!) {
                assertThat(sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
            }
        }

        assertThat(shopifyClient.orders).hasSize(1)
        assertThat(shopifyClient.draftOrders).isEmpty()
    }

    @Test
    fun `currency of faire order is pushed to shopify`() {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)

        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                        includesTester = true,
                        testerPriceCents = 420_00,
                    ),
                    InternalOrderItem(
                        productToken = faireProducts[3].token,
                        productOptionToken = faireProducts[3].options[0].token,
                        quantity = 420,
                        brandPriceCents = 420_00,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                brandCurrency = CurrencyUnit.EUR,
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        assertThat(shopifyClient.orders.values.firstOrNull { order -> order.name == getOrderNameFromToken(faireOrder.token!!) }?.currency)
            .isEqualTo(faireOrder.brandCurrency.toString())
    }

    @Test
    fun `sync existing relay email customer ID if we find one on Shopify`() {
        val retailerToken = Token.generate<RETAILER>()

        // Create a customer with relay email
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
            retailerToken = retailerToken,
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).isEmpty()
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL))).hasSize(1)

        val newCustomerId = shopifyClient.createNewCustomer(ShopifyCustomer(email = "test2@test.com")).id!!

        transactor.callPrimary { session ->
            val dbShopifyCustomerMatch = session.createYawnCriteria(DbShopifyCustomerMatchTable).list().single()

      /*
      Simulate the customer being changed on Shopify.

      Honestly I don't really understand the mechanism for getting in this state on Shopify's side.
      But it's possible that the customer ID saved in our DB doesn't match the one for the relay email on Shopify.
      */
            dbShopifyCustomerMatch.shopify_id = newCustomerId
            session.save(dbShopifyCustomerMatch)
        }

        // Push another order with relay email
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
            retailerToken = retailerToken,
        )

        assertThat(shopifyClient.orders).hasSize(2)
        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).isEmpty()
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL))).hasSize(1)
    }

    @Test
    fun `deduplicate shopify customer tags`() {
        val retailerToken = Token.generate<RETAILER>()

        shopifyClient.createNewCustomer(
            ShopifyCustomer(
                email = DEFAULT_EMAIL,
                firstName = "Test",
                lastName = "User",
                tags = "Faire, Wholesale",
            ),
        )

        with(searchShopifyCustomersByEmail(DEFAULT_EMAIL)) {
            assertThat(this).hasSize(1)
            assertThat(this.single().tags).isEqualTo("Faire, Wholesale")
        }

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
            retailerToken = retailerToken,
        )

        with(searchShopifyCustomersByEmail(DEFAULT_EMAIL)) {
            assertThat(this).hasSize(1)
            assertThat(this.single().tags).isEqualTo("Faire, Wholesale")
        }
    }

    @Test
    fun `sync existing customer with exact matching email if we find multiple customers`() {
        val retailerToken = Token.generate<RETAILER>()

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
            retailerToken = retailerToken,
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).isEmpty()

        shopifyClient.createNewCustomer(
            ShopifyCustomer(
                email = DEFAULT_EMAIL,
                firstName = "Test",
                lastName = "User",
            ),
        )
        shopifyClient.createNewCustomer(
            ShopifyCustomer(
                email = "test+other@test.com", // Different email but it will still be returned by Shopify's search endpoint
                firstName = "Test",
                lastName = "User",
            ),
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).hasSize(2)

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
            retailerToken = retailerToken,
        )

        val latestOrder = shopifyClient.orders.maxBy { it.key }.value
        assertThat(latestOrder.customer!!.email).isEqualTo(DEFAULT_EMAIL)
    }

    @Test
    fun `sync existing customer with faire tag if we find multiple customers`() {
        val retailerToken = Token.generate<RETAILER>()

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
            retailerToken = retailerToken,
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).isEmpty()

        shopifyClient.createNewCustomer(
            ShopifyCustomer(
                email = "test+real@test.com",
                firstName = "Test",
                lastName = "User",
                tags = "faire, wholesale",
            ),
        )

        shopifyClient.createNewCustomer(
            ShopifyCustomer(
                email = "test+other@test.com",
                firstName = "Test",
                lastName = "User",
                tags = "wholesale",
            ),
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).hasSize(2)

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
            retailerToken = retailerToken,
        )

        val latestOrder = shopifyClient.orders.maxBy { it.key }.value
        assertThat(latestOrder.customer!!.email).isEqualTo("test+real@test.com")
    }

    @Test
    fun `sync existing customer with most orders if we find multiple customers`() {
        val retailerToken = Token.generate<RETAILER>()

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
            retailerToken = retailerToken,
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).isEmpty()

        shopifyClient.createNewCustomer(
            ShopifyCustomer(
                email = "test+real@test.com",
                firstName = "Test",
                lastName = "User",
                ordersCount = 1,
            ),
        )

        shopifyClient.createNewCustomer(
            ShopifyCustomer(
                email = "test+other@test.com",
                firstName = "Test",
                lastName = "User",
                ordersCount = 2,
            ),
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).hasSize(2)

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
            retailerToken = retailerToken,
        )

        val latestOrder = shopifyClient.orders.maxBy { it.key }.value
        assertThat(latestOrder.customer!!.email).isEqualTo("test+other@test.com")
    }

    @Test
    fun `sync relay email when retailer did not opt in or out of sharing email with brand`() {
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = null,
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).isEmpty()
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL)).single().email)
            .isEqualTo(getRelayEmail(DEFAULT_EMAIL))
    }

    @Test
    fun `with Klaviyo relay contacts on, the relay email is the brand's Klaviyo alias when one exists`() {
        settingsMutator.writeSingleValue(CoreCrmSetting.ENABLE_KLAVIYO_RELAY_CONTACTS_261030, true)
        val customerEmail = EmailAddress(DEFAULT_EMAIL)
        val klaviyoAlias = emailRelayerAliasService.createOrGetRelayEmailAliasAddress(
            emailAddress = customerEmail,
            contextIdentifier = brandsPosTester.brandToken.id,
            creationEventType = KLAVIYO_CONTACT_SYNC,
        )

        pushOrderWithEmailOptInData(email = DEFAULT_EMAIL, shareCustomerEmailOptIn = false)

        assertThat(searchShopifyCustomersByEmail(klaviyoAlias.emailAddress)).hasSize(1)
        assertThat(emailRelayerAliasService.getRelayEmailAliasAddress(customerEmail, brandsPosTester.posMerchantId)).isNull()
    }

    @Test
    fun `with Klaviyo relay contacts on, the relay email is created under the brand when no alias exists`() {
        settingsMutator.writeSingleValue(CoreCrmSetting.ENABLE_KLAVIYO_RELAY_CONTACTS_261030, true)
        val customerEmail = EmailAddress(DEFAULT_EMAIL)

        pushOrderWithEmailOptInData(email = DEFAULT_EMAIL, shareCustomerEmailOptIn = false)

        val brandAlias = emailRelayerAliasService.getRelayEmailAliasAddress(customerEmail, brandsPosTester.brandToken.id)
        assertThat(brandAlias).isNotNull()
        assertThat(searchShopifyCustomersByEmail(brandAlias!!.emailAddress)).hasSize(1)
        assertThat(emailRelayerAliasService.getRelayEmailAliasAddress(customerEmail, brandsPosTester.posMerchantId)).isNull()
        assertAliasOwnedByPushingBrand(brandAlias)
    }

    @Test
    fun `with Klaviyo relay contacts on, the brand relay alias is stored under the lowercased email`() {
        settingsMutator.writeSingleValue(CoreCrmSetting.ENABLE_KLAVIYO_RELAY_CONTACTS_261030, true)

        pushOrderWithEmailOptInData(email = MIXED_CASE_EMAIL, shareCustomerEmailOptIn = false)

        val brandAlias = emailRelayerAliasService.getRelayEmailAliasAddress(EmailAddress(DEFAULT_EMAIL), brandsPosTester.brandToken.id)
        assertThat(brandAlias).isNotNull()
        assertThat(emailRelayerAliasService.getEmailAddressByAlias(brandAlias!!.localPart())?.emailAddress).isEqualTo(DEFAULT_EMAIL)
    }

    @Test
    fun `with Klaviyo relay contacts on, the relay email stays the Shopify alias when one exists`() {
        settingsMutator.writeSingleValue(CoreCrmSetting.ENABLE_KLAVIYO_RELAY_CONTACTS_261030, true)
        val customerEmail = EmailAddress(DEFAULT_EMAIL)
        val shopifyAlias = getRelayEmail(DEFAULT_EMAIL)

        pushOrderWithEmailOptInData(email = DEFAULT_EMAIL, shareCustomerEmailOptIn = false)

        assertThat(searchShopifyCustomersByEmail(shopifyAlias)).hasSize(1)
        assertThat(emailRelayerAliasService.getRelayEmailAliasAddress(customerEmail, brandsPosTester.brandToken.id)).isNull()
    }

    @Test
    fun `with Klaviyo relay contacts off, an existing brand relay alias is still reused`() {
        val customerEmail = EmailAddress(DEFAULT_EMAIL)
        val brandAlias = emailRelayerAliasService.createOrGetRelayEmailAliasAddress(
            emailAddress = customerEmail,
            contextIdentifier = brandsPosTester.brandToken.id,
            creationEventType = BRAND_ORDER_CREATION,
        )

        pushOrderWithEmailOptInData(email = DEFAULT_EMAIL, shareCustomerEmailOptIn = false)

        assertThat(searchShopifyCustomersByEmail(brandAlias.emailAddress)).hasSize(1)
        assertThat(emailRelayerAliasService.getRelayEmailAliasAddress(customerEmail, brandsPosTester.posMerchantId)).isNull()
    }

    @Test
    fun `sync relay email when retailer opted out of sharing email with brand`() {
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL)).isEmpty()
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL)).single().email)
            .isEqualTo(getRelayEmail(DEFAULT_EMAIL))
        val shopifyAlias = emailRelayerAliasService.getRelayEmailAliasAddress(
            EmailAddress(DEFAULT_EMAIL),
            brandsPosTester.posMerchantId,
        )
        assertAliasOwnedByPushingBrand(shopifyAlias!!)
    }

    @Test
    fun `sync original retailer email when retailer opted into sharing email with brand`() {
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
        )

        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL).single().email).isEqualTo(DEFAULT_EMAIL)
    }

    @Test
    fun `do not sync relay email when customer with same email is already a customer of the shopify store`() {
        // Initially push order to create customer on Shopify
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
        )

        // Customer with original email created on Shopify
        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL).single().email).isEqualTo(DEFAULT_EMAIL)

        // Push order that would normally cause relay email to be synced
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
        )

        // Customer using relay email is NOT created
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL))).isEmpty()
    }

    @Test
    fun `sync relay email when search for customer with matching email fails`() {
        // Initially push order to create customer on Shopify
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
        )

        // Customer with original email created on Shopify
        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL).single().email).isEqualTo(DEFAULT_EMAIL)
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL))).isEmpty()

        shopifyClient.failOnSearchShopifyCustomer = true
        shopifyClient.searchShopifyCustomerByEmailErrorResult = ApiFailureReason.VERSION_MISMATCH

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
        )

        shopifyClient.failOnSearchShopifyCustomer = false

        assertThat(
            TestErrorAppender.takeLastMessagesContaining("Error searching for customer with email on Shopify"),
        ).isNotEmpty()
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL)).single().email)
            .isEqualTo(getRelayEmail(DEFAULT_EMAIL))
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `sync relay email when pos link is missing customer pull capability`() {
        removeCustomerPullCapability()

        // Initially push order to create customer on Shopify
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
        )

        // Customer with original email created on Shopify
        assertThat(searchShopifyCustomersByEmail(DEFAULT_EMAIL).single().email).isEqualTo(DEFAULT_EMAIL)
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL))).isEmpty()

        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
        )

        assertThat(
            TestWarningAppender.takeLastMessagesContaining(
                "Missing $CUSTOMER_PULL ability, cannot check if customer exists on Shopify",
            ),
        ).isNotEmpty()
        assertThat(searchShopifyCustomersByEmail(getRelayEmail(DEFAULT_EMAIL)).single().email)
            .isEqualTo(getRelayEmail(DEFAULT_EMAIL))
    }

    @Test
    fun `use id of customer with matching email instead of persisted customer match id when syncing order to Shopify`() {
        // Create customer using relay email
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
        )

        val createdOrderId = shopifyClient.orders.values.single().id

        val matchedCustomerShopifyId = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbShopifyCustomerMatchTable) { matches ->
                project(matches.shopify_id)
            }.list().single()
        }

        val newCustomerId = shopifyClient.createNewCustomer(ShopifyCustomer(email = DEFAULT_EMAIL)).id

        assertThat(matchedCustomerShopifyId).isNotEqualTo(newCustomerId)

        // Sync order to Shopify using email that matches the new customer
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = true,
        )

        val newOrder = shopifyClient.orders.values.single { it.id != createdOrderId }

        assertThat(newOrder.customer!!.id).isEqualTo(newCustomerId)
    }

    @Test
    fun `redact consumer PII when pushing order to Shopify`() {
        pushOrderWithEmailOptInData(
            email = DEFAULT_EMAIL,
            shareCustomerEmailOptIn = false,
        )

        val orderRecords = posEntityKinesisJsonTestUtils.getRecordsForEntityType(POS_ORDER)

        for (orderRecord in orderRecords) {
            val orderFromEncodedJson = gson.fromJson<ShopifyOrder>(Gzip.decodeFromBase64String(orderRecord.encodedJson!!))
            with(orderFromEncodedJson) {
                assertThat(billingAddress).isNull()
                assertThat(shippingAddress).isNull()
                assertThat(email).isNull()
                assertThat(phone).isNull()
                assertThat(customer!!.acceptsMarketing).isNull()
                assertThat(customer!!.email).isNull()
                assertThat(customer!!.firstName).isNull()
                assertThat(customer!!.lastName).isNull()
                assertThat(customer!!.phone).isNull()
                assertThat(customer!!.taxExempt).isNull()
                assertThat(customer!!.tags).isNull()
            }
        }
    }

    @Test
    fun `ShopifyBrandOrderPusherJob is skipped when onboarding not completed on Shopify`() {
        createFakeOrder(Token.generate<RETAILER>().id)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.resetIntegrationOnboardingStage()

        jobResultsTracker.trackResultsFor<ShopifyBrandOrderPusherJob>()

        taskRunner.runTask<ShopifyBrandOrderPusherTask>()

        with(jobResultsTracker.getJobRunResults<ShopifyBrandOrderPusherJob>().single()) {
            assertThat(this.state).isEqualTo(RunState.SKIPPED)
            assertThat(this.message).isEqualTo("Brand hasn't finished integration onboarding flow yet.")
        }

        // Order is not pushed to Shopify
        assertThat(shopifyClient.orders).isEmpty()
    }

    private fun pushThreeOrdersWithTokenDueAfterFirstOrder(): MidJobShopifyTokenExpiry.ExpiringToken {
        brandsPosTester.togglePushOrderSetting(true)
        clock.advance(1, TimeUnit.MINUTES)
        createFakeOrder("r_retailer1")
        createFakeOrder("r_retailer2")
        createFakeOrder("r_retailer3")
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.toggleAutomaticSkuMatching(true)
        clock.advance(2, TimeUnit.HOURS)
        val expiringToken = midJobShopifyTokenExpiry.makeTokenDueAfterFirstCall(brandsPosTester)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        return expiringToken
    }

    private fun createFakeOrder(retailer: String): String {
        return brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = retailer,
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[0].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                        includesTester = true,
                        testerPriceCents = 420_00,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
            ),
        ).token!!
    }

    private fun getTimestampIterator(): TimestampIterator? {
        return timestampIteratorTestHelper.getTimestampIterator(
            job = ShopifyBrandOrderPusherJob(brandsPosTester.brandLinkToken!!),
            name = ShopifyBrandOrderPusherConfig.uniqueIdentifierName,
        )
    }

    private fun assertOrderMatchCreatePersisted() {
        transactor.callPrimaryReadOnly { session ->
            with(TestBrandOrderMatches.getSingleOrderMatch(session)) {
                assertThat(sync_state).isEqualTo(SyncState.CREATE_PERSISTED)
                assertThat(failure_reason).isNull()
                assertThat(failed_at).isNull()
                assertThat(remaining_retries).isEqualTo(0)
                assertThat(pos_order).isNotNull()
                assertThat(pos_order!!.items).hasSize(1)
            }
        }
    }

    private fun removeCustomerPullCapability() {
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            dbPosLink.updateAbilities((LinkCapability.entries - CUSTOMER_PULL).toSet())
            session.update(dbPosLink)
        }
    }

    private fun searchShopifyCustomersByEmail(email: String): List<ShopifyCustomer> {
        return shopifyClient.searchShopifyCustomersByEmail(
            posCredentials = PosCredentials(
                accessToken = brandsPosTester.posAccessToken,
                merchantId = brandsPosTester.posMerchantId,
            ),
            email = email,
        ).customers
    }

    private fun pushOrderWithEmailOptInData(
        email: String,
        shareCustomerEmailOptIn: Boolean?,
        retailerToken: Token<RETAILER>? = null,
    ) {
        brandFaireInternalClient.createOrderWithDefaults(
            brandOrder = InternalBrandOrder(
                retailerToken = retailerToken?.id,
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProducts[1].token,
                        productOptionToken = faireProducts[1].options[0].token,
                        quantity = 42,
                        brandPriceCents = 420,
                    ),
                ),
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                customer = InternalBrandOrder.Customer(
                    firstName = "John",
                    lastName = "Doe",
                    email = email,
                    shareEmailOptIn = shareCustomerEmailOptIn,
                ),
            ),
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.toggleAutomaticSkuMatching(true)

        // Run shopify order pusher
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
    }

    private fun assertAliasOwnedByPushingBrand(alias: EmailAddress) {
        assertThat(emailRelayerAliasService.getBrandTokenByAlias(alias.localPart()))
            .isEqualTo(brandsPosTester.brandToken.id)
    }

    private fun getRelayEmail(email: String): String {
        val parsedEmail = EmailAddress.parse(email)!!
        return emailRelayerAliasService.createOrGetRelayEmailAliasAddress(
            emailAddress = parsedEmail,
            contextIdentifier = brandsPosTester.posMerchantId,
            creationEventType = BRAND_ORDER_CREATION,
        ).emailAddress
    }
}

private fun getOrderNameFromToken(token: String): String {
    return "#${token.substring(3, token.length).uppercase()}"
}

private fun simulateOrderPullCreateFailed(session: ReadSession, orderMatch: DbFaireBrandOrderMatch) {
    orderMatch.syncStateManager.createFailed()
}
