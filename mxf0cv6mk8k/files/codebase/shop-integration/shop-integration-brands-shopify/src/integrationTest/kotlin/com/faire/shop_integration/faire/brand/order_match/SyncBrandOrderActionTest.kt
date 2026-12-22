package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.BrandOrderMatchDetail
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CANCELLED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_PERSISTED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_SUCCEEDED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.NOT_READY_FOR_CREATE
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.PRE_SEND
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.READY_FOR_CREATE
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.START
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.tasks.TestTaskRunner
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.configureIndexedFaireProduct
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.isNotFoundContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class SyncBrandOrderActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var brandOrderMatchAdvancer: TestBrandOrderMatchAdvancer

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.togglePushOrderSetting(false)
        brandsPosTester.toggleAutomaticSkuMatching(true)
    }

    @Test
    fun `sync invalid order`() {
        assertThatThrownBy {
            brandsPosTester.requestManualSync("bo_orderToken")
        }.isNotFoundContaining("brand orders [bo_orderToken] not found")
    }

    @Test
    fun `result for each state in a convertible order`() {
        val faireProduct = productBuilderProvider.get()
            .configureIndexedFaireProduct(productIndex = 42)
            .build(brandsPosTester.brandToken)
        shopifyClient.addProduct(TestShopifyProductFactory.buildShopifyProduct(42))
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val orderTokenMap = setupTestOrdersInAllSyncStates(faireProduct)
        // 0 have been pushed
        assertThat(shopifyClient.orders).isEmpty()

        for (syncState in listOf(START, NOT_READY_FOR_CREATE, READY_FOR_CREATE, CREATE_FAILED)) {
            assertSyncBrandOrderAction(
                orderToken = orderTokenMap.getValue(syncState),
                expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
                expectedFinalState = READY_FOR_CREATE,
            )
        }
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CREATE_MAYBE_FAILED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
            expectedFinalState = CREATE_MAYBE_FAILED,
        )
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CREATE_SUCCEEDED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.SUCCESS,
            expectedFinalState = CREATE_SUCCEEDED,
        )
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CREATE_PERSISTED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.SUCCESS,
            expectedFinalState = CREATE_PERSISTED,
        )
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CANCELLED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
            expectedFinalState = READY_FOR_CREATE,
        )

        brandsPosTester.togglePushOrderSetting(true)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        // since there are matches, everything createable should get created, regardless of previous state
        assertClientOrderNames(
            shopifyClient.orders.map { it.value.name!! },
            listOf(
                orderTokenMap.getValue(START),
                orderTokenMap.getValue(NOT_READY_FOR_CREATE),
                orderTokenMap.getValue(READY_FOR_CREATE),
                orderTokenMap.getValue(CREATE_FAILED),
                orderTokenMap.getValue(CANCELLED),
            ),
        )
    }

    @Test
    fun `result for each state in a convertible order with 0 remainingRetries`() {
        val faireProduct = productBuilderProvider.get()
            .configureIndexedFaireProduct(productIndex = 42)
            .build(brandsPosTester.brandToken)
        shopifyClient.addProduct(TestShopifyProductFactory.buildShopifyProduct(42))
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val orderTokenMap = setupTestOrdersInAllSyncStates(faireProduct)
        // 0 have been pushed
        assertThat(shopifyClient.orders).isEmpty()

        // set the manual retries to 0
        transactor.callPrimary { session ->
            for (syncState in listOf(START, NOT_READY_FOR_CREATE, READY_FOR_CREATE, CREATE_FAILED, CREATE_MAYBE_FAILED)) {
                val dbMatch = FaireBrandOrderMatchQueries.singleOrNullByBrandOrderToken(
                    session = session,
                    posLinkId = brandsPosTester.posLinkId!!,
                    brandOrderToken = orderTokenMap.getValue(syncState).toToken(),
                )!!

                dbMatch.setManualPush(clock.currentInstant(), 0)
            }
        }
        for (syncState in listOf(START, NOT_READY_FOR_CREATE, READY_FOR_CREATE, CREATE_FAILED)) {
            assertSyncBrandOrderAction(
                orderToken = orderTokenMap.getValue(syncState),
                expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
                expectedFinalState = READY_FOR_CREATE,
            )
        }
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CREATE_MAYBE_FAILED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
            expectedFinalState = CREATE_MAYBE_FAILED,
        )
    }

    @Test
    fun `result for each state in a non-convertible order`() {
        val faireProductWithNegativePrice = productBuilderProvider.get()
            .setName("Faire Product - 42")
            .setLifecycleState(PUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Option1", value_ = "OptionValue 42.0")),
                brandCode = "sku-42.0",
            ) {
                lifecycleState = PUBLISHED
                prices = listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(amount = -10L, currencyCode = "USD"),
                        retailPrice = moneyOf(amount = -20L, currencyCode = "USD"),
                    ),
                )
            }
            .build(brandsPosTester.brandToken)
        brandsPosTester.runFaireBrandPullTasks()

        val orderTokenMap = setupTestOrdersInAllSyncStates(faireProductWithNegativePrice)
        // 0 have been pushed
        assertThat(shopifyClient.orders).isEmpty()

        for (syncState in listOf(START, NOT_READY_FOR_CREATE, READY_FOR_CREATE, CREATE_FAILED)) {
            assertSyncBrandOrderAction(
                orderToken = orderTokenMap.getValue(syncState),
                expectedResponseStatus = BrandOrderMatchDetail.SyncState.CAN_NOT_PUSH,
                expectedFinalState = NOT_READY_FOR_CREATE,
            )
        }
        assertThat(TestErrorAppender.removeMessagesContaining("Total price after discounts must be non-negative")).isTrue()

        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(PRE_SEND),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
            expectedFinalState = PRE_SEND,
        )
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CREATE_MAYBE_FAILED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
            expectedFinalState = CREATE_MAYBE_FAILED,
        )
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CREATE_SUCCEEDED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.SUCCESS,
            expectedFinalState = CREATE_SUCCEEDED,
        )
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CREATE_PERSISTED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.SUCCESS,
            expectedFinalState = CREATE_PERSISTED,
        )
        assertSyncBrandOrderAction(
            orderToken = orderTokenMap.getValue(CANCELLED),
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.CAN_NOT_PUSH,
            expectedFinalState = NOT_READY_FOR_CREATE,
        )
        assertThat(TestErrorAppender.removeMessagesContaining("Total price after discounts must be non-negative")).isTrue()

        brandsPosTester.togglePushOrderSetting(true)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        // since the total price is still negative, none of the orders can convert
        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `syncs order that whose sync was CANCELLED and then re-requested`() {
        val faireProduct = productBuilderProvider.get()
            .configureIndexedFaireProduct(productIndex = 420)
            .build(brandsPosTester.brandToken)
        shopifyClient.addProduct(TestShopifyProductFactory.buildShopifyProduct(420))

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val order = setupTestOrder(
            faireProduct = faireProduct,
            syncState = CANCELLED,
        )

        // 0 have been pushed
        assertThat(shopifyClient.orders).isEmpty()

        assertSyncBrandOrderAction(
            orderToken = order.token!!,
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
            expectedFinalState = READY_FOR_CREATE,
        )

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.togglePushOrderSetting(true)
        taskRunner.runTask<ShopifyBrandOrderPusherTask>()
        // Order should be pushed
        assertClientOrderNames(shopifyClient.orders.map { it.value.name!! }, listOf(order.token!!))
    }

    @Test
    fun `If manual push has been triggered then the sync state should be shown as pending`() {
        val faireProduct = productBuilderProvider.get()
            .configureIndexedFaireProduct(productIndex = 420)
            .build(brandsPosTester.brandToken)
        shopifyClient.addProduct(TestShopifyProductFactory.buildShopifyProduct(420))

        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        shopifyIntegrationTester.runPullTasks()

        val testOrder = setupTestOrder(
            faireProduct = faireProduct,
            syncState = CANCELLED,
        )

        // 0 have been pushed
        assertThat(shopifyClient.orders).isEmpty()

        assertSyncBrandOrderAction(
            orderToken = testOrder.token!!,
            expectedResponseStatus = BrandOrderMatchDetail.SyncState.PENDING,
            expectedFinalState = READY_FOR_CREATE,
        )

        val result = brandsPosTester.requestManualSync(testOrder.token!!)
        assertThat(result.getValue(testOrder.token!!).sync_state).isEqualTo(BrandOrderMatchDetail.SyncState.PENDING)
    }

    private fun setupTestOrdersInAllSyncStates(faireProduct: Product): MutableMap<SyncState, String> {
        val orderTokens: MutableMap<SyncState, String> = mutableMapOf()
        for (syncState in SyncState.entries) {
            clock.advance(2, TimeUnit.HOURS)
            val order = setupTestOrder(
                faireProduct = faireProduct,
                syncState = syncState,
            )
            orderTokens[syncState] = order.token!!
        }
        return orderTokens
    }

    private fun setupTestOrder(
        faireProduct: Product,
        syncState: SyncState,
    ): InternalBrandOrder {
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                retailerToken = "r_defaulttoken",
                state = BrandOrder.State.PROCESSING,
                processingAt = clock.currentTimeMillis(),
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options[0].token,
                        quantity = 42,
                        brandPriceCents = faireProduct.options[0].prices.singleOrNull()?.wholesalePrice?.amountCents ?: 420,
                    ),
                ),
            ),
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runFaireBrandPullTasks()
        brandOrderMatchAdvancer.advanceOrderMatchTo(
            finalSyncState = syncState,
            orderToken = order.token!!,
            posLinkId = brandsPosTester.posLinkId!!,
            posOrderExternalId = clock.currentTimeMillis().toString(),
        )
        return order
    }

    private fun assertSyncBrandOrderAction(
        orderToken: String,
        expectedResponseStatus: BrandOrderMatchDetail.SyncState,
        expectedFinalState: SyncState,
    ) {
        logger.info { "Asserting $orderToken in $expectedFinalState and returns $expectedResponseStatus" }
        val response = brandsPosTester.requestManualSync(orderToken).entries.single().value
        transactor.callPrimary { session ->
            val orderMatch = brandOrderMatchAdvancer.getUniqueFaireBrandOrderMatchByToken(session, orderToken)
            assertThat(orderMatch.sync_state).isEqualTo(expectedFinalState)
        }
        assertThat(response.sync_state).isEqualTo(expectedResponseStatus)
    }
}

private fun assertClientOrderNames(orderNames: List<String>, orderTokens: List<String>) {
    val expectedOrderNames = orderTokens.map { token ->
        "#${token.substring(3, token.length).uppercase()}"
    }
    assertThat(orderNames.sorted()).isEqualTo(expectedOrderNames.sorted())
}
