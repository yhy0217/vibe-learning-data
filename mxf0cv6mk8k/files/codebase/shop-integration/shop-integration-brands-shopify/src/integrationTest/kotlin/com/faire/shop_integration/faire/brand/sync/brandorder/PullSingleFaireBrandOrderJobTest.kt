package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderTable
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionTable
import com.faire.shop_integration.faire.brand.DbFaireBrandProductTable
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.brand.FaireProductOptionSeed
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.PushSingleShopifyBrandOrderJob
import com.faire.shop_integration.syncpos.shopify.ShopifyShopIdQueries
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
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class PullSingleFaireBrandOrderJobTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var refreshableGlobalLock: RefreshableGlobalLock

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `PullSingleFaireBrandOrderJob pulls orders and missing products in orders from Faire`() {
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)

        val product1 = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val product2 = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            options = listOf(
                FaireProductOptionSeed(brandCode = "FIRST-OPTION", variations = listOf(ProductVariation(name = "Size", value_ = "Small"))),
                FaireProductOptionSeed(brandCode = "SECOND-OPTION", variations = listOf(ProductVariation(name = "Size", value_ = "Large"))),
            ),
        )
        // Third product should not get pulled
        brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)

        val order1 = createOrderForProduct(product1.token, product1.options[0].token)
        val order2 = createOrderForProduct(product2.token, product2.options[1].token)

        publishPullJob(order1)
        publishPullJob(order2)

        // Check that persisted brand orders match the orders we created in Faire
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandOrderTable).list().map { it.token }
            },
        ).containsExactlyInAnyOrder(order1.token!!.toToken(), order2.token!!.toToken())

        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandProductTable).list().map { it.token }
            },
        ).containsExactlyInAnyOrder(product1.token!!.toToken(), product2.token!!.toToken())

        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandProductOptionTable).list().map { it.token }
            },
        ).containsExactlyInAnyOrder(
            product1.options[0].token!!.toToken(),
            product2.options[1].token!!.toToken(),
        )

        eventBus.setEventConsumptionPaused<ProductEvent>(false)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)
    }

    @Test
    fun `PullSingleFaireBrandOrderJob syncs orders from Faire to Shopify`() {
        transactor.callPrimary { session ->
            // Delete the Shopify Shop ID so that we're forced to pull from the Shopify client
            val dbShopifyShopId = ShopifyShopIdQueries.singleOrNullByPosLinkId(session, brandsPosTester.posLinkId!!)!!
            session.delete(dbShopifyShopId)
        }

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 2,
        )
        clock.advance(1, TimeUnit.HOURS)

        val faireProduct1 = testProducts.faireProducts[0]
        val faireProduct2 = testProducts.faireProducts[1]

        val shopifyProduct1 = testProducts.shopifyProducts[0]
        val shopifyProduct2 = testProducts.shopifyProducts[1]

        val order1 = createOrderForProduct(
            faireProduct1.token,
            faireProduct1.options[0].token,
            customer = InternalBrandOrder.Customer(email = "test@faire.com"),
            processingAt = clock.currentTimeMillis(),
        )
        val order2 = createOrderForProduct(
            faireProduct2.token,
            faireProduct2.options[1].token,
            customer = InternalBrandOrder.Customer(email = "test@faire.com"),
            processingAt = clock.currentTimeMillis(),
        )

        publishPullJob(order1)
        publishPullJob(order2)

        val lineItemsByShopifyOrder = shopifyClient.orders.map { it.value.lineItems }
        val variantIdsByShopifyOrder = lineItemsByShopifyOrder.map { it.map { lineItem -> lineItem.variantId } }

        // Orders from Faire are successfully pushed to Shopify
        assertThat(variantIdsByShopifyOrder).containsExactlyInAnyOrder(
            listOf(shopifyProduct1.variants[0].id!!),
            listOf(shopifyProduct2.variants[1].id!!),
        )
    }

    @Test
    fun `PullSingleFaireBrandOrderJob does not pull orders when brandContactedAt null`() {
        val now = clock.currentTimeMillis()
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)

        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                createdAt = now,
                updatedAt = now,
                brandContactedAt = null,
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
            ),
            applyTimestamps = false,
        )

        publishPullJob(order)

        // Check that no orders were persisted
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandOrderTable).list().map { it.token }
            },
        ).isEmpty()
    }

    @Test
    fun `PullSingleFaireBrandOrderJob processes the job when it can acquire the lock`() {
        jobResultsTracker.trackResultsFor<PullSingleFaireBrandOrderJob>()

        brandsPosTester.toggleAutomaticSkuMatching(true)
        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()
        val order = createOrderForProduct(
            faireProduct.token,
            faireProduct.options[0].token,
            processingAt = clock.currentTimeMillis(),
        )

        val job = PullSingleFaireBrandOrderJob(
            identifierToken = brandsPosTester.brandToken,
            brandOrderToken = order.token!!.toToken(),
            splitBrandOrderToken = null,
        )

        // Acquire lock and then try to acquire it again in the job handler
        refreshableGlobalLock.tryAcquire(
            lockName = job.lockName,
            lockDuration = JobLocker.DEFAULT_LOCK_DURATION,
        ) {
            jobPublisher.publish(job)
        }

        val runResults = jobResultsTracker.getJobRunResults<PullSingleFaireBrandOrderJob>()
        assertThat(runResults.single().state).isEqualTo(RunState.SKIPPED)

        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            assertThat(dbFaireBrandOrder).isNull()
        }
    }

    @Test
    fun `PushSingleShopifyBrandOrderJob is skipped when onboarding not completed on Shopify`() {
        jobResultsTracker.trackResultsFor<PushSingleShopifyBrandOrderJob>()

        brandsPosTester.resetIntegrationOnboardingStage()

        val faireProduct = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.single()
        val order = createOrderForProduct(faireProduct.token, faireProduct.options[0].token)

        publishPullJob(order)

        with(jobResultsTracker.getJobRunResults<PushSingleShopifyBrandOrderJob>().single()) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Brand hasn't finished integration onboarding flow yet.")
        }

        // Order is not pushed to Shopify
        assertThat(shopifyClient.orders).isEmpty()
    }

    @Test
    fun `PullSingleFaireBrandOrderJob publishes inventory resync job for canceled order with null brandContactedAt`() {
        val order = createOrderWithState(
            state = BrandOrder.State.CANCELED,
            brandContactedAt = null,
            processingAt = null,
        )

        val resyncJobs = pullAndTakeResyncJobs(order)
        assertThat(resyncJobs).hasSize(1)
        assertThat(resyncJobs.single().brandOrderToken).isEqualTo(order.token!!.toToken<BRAND_ORDER>())
    }

    @Test
    fun `PullSingleFaireBrandOrderJob publishes inventory resync job for canceled order with null processingAt`() {
        val order = createOrderWithState(
            state = BrandOrder.State.CANCELED,
            brandContactedAt = clock.currentTimeMillis(),
            processingAt = null,
        )

        val resyncJobs = pullAndTakeResyncJobs(order)
        assertThat(resyncJobs).hasSize(1)
        assertThat(resyncJobs.single().brandOrderToken).isEqualTo(order.token!!.toToken<BRAND_ORDER>())
    }

    @Test
    fun `PullSingleFaireBrandOrderJob does not publish inventory resync job for canceled order with both timestamps set`() {
        val order = createOrderWithState(
            state = BrandOrder.State.CANCELED,
            brandContactedAt = clock.currentTimeMillis(),
            processingAt = clock.currentTimeMillis(),
        )

        assertThat(pullAndTakeResyncJobs(order)).isEmpty()
    }

    @Test
    fun `PullSingleFaireBrandOrderJob does not publish inventory resync job for non-canceled order`() {
        val order = createOrderWithState(
            state = BrandOrder.State.PROCESSING,
            brandContactedAt = clock.currentTimeMillis(),
            processingAt = clock.currentTimeMillis(),
        )

        assertThat(pullAndTakeResyncJobs(order)).isEmpty()
    }

    private fun createOrderForProduct(
        productToken: String?,
        productOptionToken: String?,
        customer: InternalBrandOrder.Customer? = null,
        processingAt: Long? = null,
    ): InternalBrandOrder = brandFaireInternalClient.createOrderWithDefaults(
        InternalBrandOrder(
            items = listOf(
                InternalOrderItem(
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                ),
            ),
            customer = customer,
            processingAt = processingAt,
        ),
    )

    private fun createOrderWithState(
        state: BrandOrder.State,
        brandContactedAt: Long?,
        processingAt: Long?,
    ): InternalBrandOrder {
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        return brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                state = state,
                brandContactedAt = brandContactedAt,
                processingAt = processingAt,
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
            ),
        )
    }

    private fun publishPullJob(order: InternalBrandOrder) {
        jobPublisher.publish(
            PullSingleFaireBrandOrderJob(
                identifierToken = brandsPosTester.brandToken,
                brandOrderToken = order.token!!.toToken(),
                splitBrandOrderToken = null,
            ),
        )
    }

    private fun pullAndTakeResyncJobs(
        order: InternalBrandOrder,
    ): List<ResyncFaireBrandInventoryOnOrderCancellationJob> {
        jobPublisher.clearJobs<ResyncFaireBrandInventoryOnOrderCancellationJob>()
        publishPullJob(order)
        return jobPublisher.takePublishedJobs<ResyncFaireBrandInventoryOnOrderCancellationJob>()
    }
}
