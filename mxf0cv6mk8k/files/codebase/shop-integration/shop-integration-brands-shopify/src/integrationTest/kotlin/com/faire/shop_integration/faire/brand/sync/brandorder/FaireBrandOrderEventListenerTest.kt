package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Product
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderTable
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.SeededProducts
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class FaireBrandOrderEventListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var randoms: TestRandoms

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var testProducts: SeededProducts

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `order sync for creation, edit, split events`() {
        createTestProducts()
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        val faireProducts = testProducts.faireProducts.subList(0, 3)
        val shopifyProducts = testProducts.shopifyProducts.subList(0, 3)

        val brandOrders = createOrdersInState(
            faireProducts = faireProducts,
            state = BrandOrder.State.NEW,
            processingAt = clock.currentTimeMillis(),
        )
        val brandOrderTokens = brandOrders.map { it.token!!.toToken<BRAND_ORDER>() }
        verifyStateForOrders(
            brandLinkToken = brandLinkToken,
            brandOrderTokens = brandOrderTokens,
            shopifyProducts = shopifyProducts,
            state = FaireBrandOrderExternalState.NEW,
            expectedVersion = 1,
        )

        // Verify no duplicate order created by duplicate event
        brandsPosTester.publishFaireOrderEvent(brandOrders[0])
        clock.advance(2, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()

        verifyStateForOrders(brandLinkToken, brandOrderTokens, shopifyProducts, FaireBrandOrderExternalState.NEW)

        val faireProduct3 = testProducts.faireProducts[3]
        val shopifyProduct3 = testProducts.shopifyProducts[3]

        // Create order items using createOrderWithDefaults, since it fills in all the default fields for us
        val itemsForEditedOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireProduct3.options[0].token,
                        productToken = faireProduct3.token,
                    ),
                ),
                state = BrandOrder.State.NEW,
                processingAt = clock.currentTimeMillis(),
            ),
        ).items
        val editedOrder = brandFaireInternalClient.updateOrder(
            brandOrders[0].copy(
                items = itemsForEditedOrder,
            ),
        )

        // Once an order is pushed to Shopify, editing will not change the order in Shopify
        jobPublisher.takePublishedJobs<PullSingleFaireBrandOrderJob>()
        randoms.enqueueNextLongValues(500L)
        brandsPosTester.publishFaireOrderEditedEvent(editedOrder)
        // A brand order edit event should generate 1 pull job, but should not update the Shopify order
        assertThat(jobPublisher.delayedJobsInQueueCount<PullSingleFaireBrandOrderJob>()).isEqualTo(1)
        jobPublisher.processDelayedJobs()
        verifyStateForOrders(brandLinkToken, brandOrderTokens, shopifyProducts, FaireBrandOrderExternalState.NEW)

        val splitOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireProduct3.options[0].token,
                        productToken = faireProduct3.token,
                    ),
                ),
                state = BrandOrder.State.NEW,
                processingAt = clock.currentTimeMillis(),
            ),
        )
        brandsPosTester.publishFaireOrderSplitEvent(brandOrders[0], splitOrder.token!!.toToken())
        clock.advance(2, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()

        verifyStateForOrders(
            brandLinkToken = brandLinkToken,
            brandOrderTokens = brandOrderTokens + splitOrder.token!!.toToken(),
            shopifyProducts = shopifyProducts + shopifyProduct3,
            state = FaireBrandOrderExternalState.NEW,
        )
    }

    @Test
    fun `order sync for processed event`() {
        createTestProducts()
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        val faireProducts = testProducts.faireProducts.subList(0, 3)
        val shopifyProducts = testProducts.shopifyProducts.subList(0, 3)

        val brandOrders = createOrdersInState(
            faireProducts = faireProducts,
            state = BrandOrder.State.NEW,
            processingAt = clock.currentTimeMillis(),
        )
        val brandOrderTokens = brandOrders.map { it.token!!.toToken<BRAND_ORDER>() }
        verifyStateForOrders(
            brandLinkToken = brandLinkToken,
            brandOrderTokens = brandOrderTokens,
            shopifyProducts = shopifyProducts,
            state = FaireBrandOrderExternalState.NEW,
            expectedVersion = 1,
        )
        for (brandOrder in brandOrders.map { brandFaireInternalClient.moveOrderToProcessing(it) }) {
            brandsPosTester.publishFaireOrderEvent(brandOrder)
        }
        clock.advance(2, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        verifyStateForOrders(
            brandLinkToken = brandLinkToken,
            brandOrderTokens = brandOrderTokens,
            shopifyProducts = shopifyProducts,
            state = FaireBrandOrderExternalState.PRE_TRANSIT,
            expectedVersion = 3,
            expectedItemsVersion = 2,
        )
    }

    @Test
    fun `order sync for cancelled event`() {
        createTestProducts()
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        val faireProducts = testProducts.faireProducts.subList(0, 3)
        val shopifyProducts = testProducts.shopifyProducts.subList(0, 3)

        val brandOrders = createOrdersInState(
            faireProducts = faireProducts,
            state = BrandOrder.State.CANCELED,
            processingAt = clock.currentTimeMillis(),
        )
        val brandOrderTokens = brandOrders.map { it.token!!.toToken<BRAND_ORDER>() }
        verifyStateForOrders(brandLinkToken, brandOrderTokens, shopifyProducts, FaireBrandOrderExternalState.CANCELED)
    }

    @Test
    fun `order update for unlinked brand`() {
        brandsPosTester.unlinkShopifySalesChannel()
        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(),
        )

        // Once an order is pushed to Shopify, editing will not change the order in Shopify
        jobPublisher.takePublishedJobs<PullSingleFaireBrandOrderJob>()
        brandsPosTester.publishFaireOrderEditedEvent(order)
        assertThat(jobPublisher.takePublishedJobs<PullSingleFaireBrandOrderJob>()).isEmpty()
    }

    @Test
    fun `upon brand order issue report approval, try to publish a PullSingleFaireBrandOrderJob`() {
        createTestProducts()
        val faireProducts = testProducts.faireProducts.subList(0, 1)

        val brandOrder = createOrdersInState(
            faireProducts = faireProducts,
            state = BrandOrder.State.DELIVERED,
            processingAt = clock.currentTimeMillis(),
        ).first()

        jobPublisher.takePublishedJobs<PullSingleFaireBrandOrderJob>()

        brandsPosTester.publishFaireOrderIssueReportApprovedEvent(brandOrder)

        clock.advance(1001L, TimeUnit.MILLISECONDS)
        jobPublisher.processDelayedJobs()
        assertThat(jobPublisher.takePublishedJobs<PullSingleFaireBrandOrderJob>()).hasSize(1)
    }

    @Test
    fun `PullSingleFaireBrandOrderJob is published with jitter`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )
        clock.advance(1, TimeUnit.HOURS)
        val faireProduct = testProducts.faireProducts.single()

        val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token,
                        productOptionToken = faireProduct.options.single().token,
                    ),
                ),
                processingAt = clock.currentTimeMillis(),
                brandToken = brandsPosTester.brandToken.id,
            ),
        )

        // Fix the jitter duration to be 1000ms for this test
        val jitterDurationMs = 1000L
        randoms.enqueueNextLongValues(jitterDurationMs)
        brandsPosTester.publishFaireOrderEvent(brandOrder)

        clock.advance(999L, TimeUnit.MILLISECONDS)
        jobPublisher.processDelayedJobs()

        assertThat(jobPublisher.delayedJobsInQueueCount<PullSingleFaireBrandOrderJob>()).isNotEqualTo(0)
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandOrderTable).list().map { it.token }
            },
        ).isEmpty()

        clock.advance(2L, TimeUnit.MILLISECONDS)
        jobPublisher.processDelayedJobs()

        assertThat(jobPublisher.delayedJobsInQueueCount<PullSingleFaireBrandOrderJob>()).isEqualTo(0)
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandOrderTable).list().map { it.token }
            },
        ).containsExactly(brandOrder.token!!.toToken())
    }

    private fun createTestProducts() {
        testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 4,
            numberOfOptionPairsPerProduct = 2,
        )

        clock.advance(1, TimeUnit.HOURS)
    }

    private fun createOrdersInState(
        faireProducts: List<Product>,
        state: BrandOrder.State,
        processingAt: Long,
    ): List<InternalBrandOrder> {
        val brandOrders = mutableListOf<InternalBrandOrder>()
        for (product in faireProducts) {
            val productOption = product.options[0]
            val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productOptionToken = productOption.token,
                            productToken = product.token,
                        ),
                    ),
                    state = state,
                    processingAt = processingAt,
                ),
            )
            brandOrders.add(brandOrder)
            brandsPosTester.publishFaireOrderEvent(brandOrder)
        }
        clock.advance(2, TimeUnit.SECONDS)
        jobPublisher.processDelayedJobs()
        return brandOrders
    }

    private fun verifyStateForOrders(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        brandOrderTokens: List<Token<BRAND_ORDER>>,
        shopifyProducts: List<ShopifyProduct>,
        state: FaireBrandOrderExternalState,
        expectedVersion: Long? = null,
        expectedItemsVersion: Long? = expectedVersion,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandOrders = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLinkToken)
                .map { it.brand_order }
            assertThat(dbFaireBrandOrders.map { it.state }).allMatch { it == state }
            assertThat(dbFaireBrandOrders).allMatch { dbBrandOrder ->
                if (expectedVersion == null) {
                    dbBrandOrder.sourceVersion > 0
                } else {
                    dbBrandOrder.sourceVersion == expectedVersion
                }
            }
            assertThat(dbFaireBrandOrders.map { it.token }).containsExactlyInAnyOrderElementsOf(brandOrderTokens)
            assertThat(dbFaireBrandOrders.flatMap { it.getItems(true) }).allMatch { dbOrderItem ->
                if (expectedItemsVersion == null) {
                    dbOrderItem.sourceVersion > 0
                } else {
                    dbOrderItem.sourceVersion == expectedItemsVersion
                }
            }
        }

        val lineItemsByShopifyOrder = shopifyClient.orders.map { it.value.lineItems }
        val variantIdsByShopifyOrder = lineItemsByShopifyOrder.map { it.map { lineItem -> lineItem.variantId } }

        val variantIdsByShopifyProduct = shopifyProducts.map { listOf(it.variants[0].id) }

        assertThat(variantIdsByShopifyOrder).containsExactlyInAnyOrderElementsOf(variantIdsByShopifyProduct)
    }
}
