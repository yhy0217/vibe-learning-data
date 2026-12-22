package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderTable
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionTable
import com.faire.shop_integration.faire.brand.DbFaireBrandProductTable
import com.faire.shop_integration.faire.brand.FaireProductOptionSeed
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIterator
import com.faire.shop_integration.sync.timestamp_iterator.TimestampIteratorTestHelper
import com.faire.shop_integration.util.toJavaInstant
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager.Companion.MIN_INCREMENT
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager.Companion.MIN_LAG_INTERVAL
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class FaireBrandOrderPullerJobHandlerTest {
    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("faireBrandOrderPullerPageSize")
            fun faireBrandOrderPullerPageSize(): Long = pageSize
        },
    )

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var timestampIteratorTestHelper: TimestampIteratorTestHelper

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var faireBrandOrderPullerJobHandler: FaireBrandOrderPullerJobHandler

    @Inject
    private lateinit var faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var job: FaireBrandOrderPullerJob
    private val pageSize = 10L

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        job = FaireBrandOrderPullerJob(brandsPosTester.brandToken)
        clock.advance(1, TimeUnit.DAYS)
    }

    @Test
    fun `can sync in different currencies`() {
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        // create an order in the present

        val orderWithEur = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
                brandCurrency = CurrencyUnit.EUR,
            ),
        )

        val orderWithUSD = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
                brandCurrency = CurrencyUnit.USD,
            ),
        )
        faireBrandOrderPullerJobHandler.handle(job)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrders = session.createYawnCriteria(DbFaireBrandOrderTable).list()

            with(dbOrders.single { it.token.id == orderWithEur.token }) {
                assertThat(currency).isEqualTo(CurrencyUnit.EUR)
            }

            with(dbOrders.single { it.token.id == orderWithUSD.token }) {
                assertThat(currency).isEqualTo(CurrencyUnit.USD)
            }
        }
    }

    @Test
    fun `can sync orders from the past with syncAll=true`() {
        val initialSyncTimeInstant = clock.currentInstant()
        val initialSyncDateTime = clock.currentDateTime()
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        // create an order in the present

        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
            ),
        )
        faireBrandOrderPullerJobHandler.handle(job)
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = session.createYawnCriteria(DbFaireBrandOrderTable).uniqueResult()!!
            assertThat(dbOrder.token.id).isEqualTo(order.token)
            assertThat(dbOrder.faire_updated_at).isEqualTo(initialSyncTimeInstant)
        }
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(initialSyncTimeInstant.minus(MIN_LAG_INTERVAL))

        // create an order in the past and demonstrate it isn't pulled
        val aWeekAgo = initialSyncDateTime.minusDays(7)
        clock.setNow(aWeekAgo)
        val oldOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
            ),
        )
        assertThat(oldOrder.createdAt).isEqualTo(aWeekAgo.millis)
        assertThat(oldOrder.updatedAt).isEqualTo(aWeekAgo.millis)

        clock.setNow(initialSyncDateTime) // reset time

        // no order pulled in by regular job
        faireBrandOrderPullerJobHandler.handle(job)
        assertDbFaireBrandOrderCountIs(1)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(initialSyncTimeInstant.plus(MIN_INCREMENT))

        // older order is pulled in with syncAll = true
        val syncAllJob = FaireBrandOrderPullerJob(identifierToken = brandsPosTester.brandToken, syncAll = true)
        faireBrandOrderPullerJobHandler.handle(syncAllJob)
        assertDbFaireBrandOrderCountIs(2)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(initialSyncTimeInstant.plus(MIN_INCREMENT))
    }

    @Test
    fun `pulling orders when products have not been pulled yet`() {
        // Disable event consumption to simulate event delay, and confirm order puller will populate products.
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)
        try {
            val product1 = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            val product2 = brandShopifyIntegrationTestHelper.seedFaireProduct(
                brandToken = brandsPosTester.brandToken,
                options = listOf(
                    FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 1"))),
                    FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 2"))),
                ),
            )
            // product3 should not be in any results
            brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)

            val order1 = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productToken = product1.token,
                            productOptionToken = product1.options[0].token,
                        ),
                    ),
                ),
            )
            val order2 = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productToken = product2.token,
                            productOptionToken = product2.options[1].token,
                        ),
                    ),
                ),
            )

            assertNoOrdersHaveBeenPersisted()
            assertNoProductsHaveBeenPersisted()

            faireBrandOrderPullerJobHandler.handle(job)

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
        } finally {
            eventBus.setEventConsumptionPaused<ProductEvent>(false)
            eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)
        }
    }

    @Test
    fun `pulling orders even after product has been deleted`() {
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)

        val order = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                    ),
                ),
            ),
        )

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = product.token!!.toToken(),
        )
        faireBrandOrderPullerJobHandler.handle(job)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val pulledOrder = session.createYawnCriteria(DbFaireBrandOrderTable).uniqueResult()!!
            assertThat(pulledOrder.token.id).isEqualTo(order.token)

            val pulledProduct = session.createYawnCriteria(DbFaireBrandProductTable).uniqueResult()!!
            with(pulledProduct) {
                assertThat(token.id).isEqualTo(product.token)
                assertThat(lifecycle_state2).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            }

            val pulledOption = session.createYawnCriteria(DbFaireBrandProductOptionTable).uniqueResult()!!
            assertThat(pulledOption.lifecycle_state2).isEqualTo(Product.LifecycleState.SOFT_DELETED)
        }
    }

    @Test
    fun `pulling orders when products have been pulled but option have not been pulled yet`() {
        val product1 = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val product2 = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            options = listOf(
                FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 1"))),
                FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 2"))),
            ),
        )

        val order1 = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product1.token,
                        productOptionToken = product1.options[0].token,
                    ),
                ),
            ),
        )

        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandProductTable).list().map { it.token }
            },
        ).containsExactlyInAnyOrder(product1.token!!.toToken(), product2.token!!.toToken())

        assertNoOrdersHaveBeenPersisted()

        val product2WithNewOption = optionMatchingTestHelper.addNewOptionToFaireProduct(
            faireProduct = product2,
            variationValue = "Color 3",
            brandToken = brandsPosTester.brandToken,
        )

        val order2 = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product2WithNewOption.token,
                        productOptionToken = product2WithNewOption.options[2].token,
                    ),
                ),
            ),
        )

        faireBrandOrderPullerJobHandler.handle(job)

        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandOrderTable).list().map { it.token }
            },
        ).containsExactlyInAnyOrder(order1.token!!.toToken(), order2.token!!.toToken())

        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandProductTable).list().map { it.token }
            },
        ).containsExactlyInAnyOrder(product1.token!!.toToken(), product2WithNewOption.token!!.toToken())

        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandProductOptionTable).list().map { it.token }
            },
        ).containsExactlyInAnyOrder(
            product1.options[0].token!!.toToken(),
            product2WithNewOption.options[0].token!!.toToken(),
            product2WithNewOption.options[1].token!!.toToken(),
            product2WithNewOption.options[2].token!!.toToken(),
        )
    }

    @Test
    fun `order update where dbFaireBrandOrder currency differs from incoming order will not change currency`() {
        // since we set default currency of all existing orders to be USD, all order updates for these existing orders
        // where the order should not be USD should update only amounts, and not any currencies
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        // create an order in the present
        val orderWithUSD = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                        brandPriceCents = 100,
                    ),
                ),
                brandCurrency = CurrencyUnit.USD,
            ),
        )

        faireBrandOrderPullerJobHandler.handle(job)

        clock.advance(1, TimeUnit.HOURS)
        brandFaireInternalClient.updateOrder(
            orderWithUSD.copy(
                items = orderWithUSD.items.map { orderItem ->
                    orderItem.copy(brandPriceCents = 200)
                },
                brandCurrency = CurrencyUnit.EUR,
            ),
        )
        clock.advance(1, TimeUnit.HOURS)
        faireBrandOrderPullerJobHandler.handle(job)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrders = session.createYawnCriteria(DbFaireBrandOrderTable).list()

            with(dbOrders.single { it.token.id == orderWithUSD.token }) {
                assertThat(currency).isEqualTo(CurrencyUnit.USD)
                val orderItem = getItems(false).single()
                // price amount was updated
                assertThat(orderItem.price.amountCents).isEqualTo(200)
                assertThat(orderItem.price.currency).isEqualTo("USD")
            }
        }
    }

    @Test
    fun `timestamp iterator updates based on external updatedAt`() {
        val initialSyncTime = clock.currentDateTime()

        // Create Faire product and order 3 weeks ago
        val threeWeeksAgo = initialSyncTime.minusDays(3 * 7)
        clock.setNow(threeWeeksAgo)
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val orderItems = listOf(
            InternalOrderItem(productToken = product.token, productOptionToken = product.options[0].token),
        )
        val order = brandFaireInternalClient.createOrderWithDefaults(InternalBrandOrder(items = orderItems))

        // Sync "now" so we're synced up to 3 weeks ago
        clock.setNow(initialSyncTime)
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))
        faireBrandOrderPullerJobHandler.handle(job)
        assertDbFaireBrandOrderCountIs(1)
        assertDbFaireBrandOrderFaireUpdatedAtIs(order.token!!.toToken(), threeWeeksAgo)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(threeWeeksAgo.toJavaInstant().minus(MIN_LAG_INTERVAL))

        // Go back in time to 2 weeks ago and create another order
        val twoWeeksAgo = initialSyncTime.minusDays(2 * 7)
        clock.setNow(twoWeeksAgo)
        val order2 = brandFaireInternalClient.createOrderWithDefaults(InternalBrandOrder(items = orderItems))

        // Sync 1 day after original sync so we're synced up to 2 weeks ago
        clock.setNow(initialSyncTime.plusDays(1))
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))
        faireBrandOrderPullerJobHandler.handle(job)
        assertDbFaireBrandOrderCountIs(2)
        assertDbFaireBrandOrderFaireUpdatedAtIs(order2.token!!.toToken(), twoWeeksAgo)
        assertThat(getTimestampIterator()!!.nextMinTime).isEqualTo(twoWeeksAgo.toJavaInstant().minus(MIN_LAG_INTERVAL))
    }

    @Test
    fun `creating order with and without tester_price works`() {
        val product = brandShopifyIntegrationTestHelper.seedFaireProduct(
            brandToken = brandsPosTester.brandToken,
            options = listOf(
                FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 1"))),
                FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 2"))),
            ),
        )
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        // create an order in the present
        val orderWithUSD = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[0].token,
                        brandPriceCents = 100,
                        testerPriceCents = 200,
                        includesTester = true,
                    ),
                    InternalOrderItem(
                        productToken = product.token,
                        productOptionToken = product.options[1].token,
                        brandPriceCents = 300,
                        includesTester = false,
                    ),
                ),
                brandCurrency = CurrencyUnit.AUD,
            ),
        )

        faireBrandOrderPullerJobHandler.handle(job)

        clock.advance(1, TimeUnit.HOURS)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrders = session.createYawnCriteria(DbFaireBrandOrderTable).list()

            val dbOrderWithUSD = dbOrders.single { it.token.id == orderWithUSD.token }
            assertThat(dbOrderWithUSD.currency).isEqualTo(CurrencyUnit.AUD)
            with(dbOrderWithUSD.getItems(false).single { it.token.id == orderWithUSD.items[0].token }) {
                assertThat(price.amountCents).isEqualTo(100)
                assertThat(price.currency).isEqualTo("AUD")
                assertThat(testerPrice).isNotNull()
                assertThat(testerPrice!!.amountCents).isEqualTo(200)
                assertThat(testerPrice!!.currency).isEqualTo("AUD")
            }

            with(dbOrderWithUSD.getItems(false).single { it.token.id == orderWithUSD.items[1].token }) {
                assertThat(price.amountCents).isEqualTo(300)
                assertThat(price.currency).isEqualTo("AUD")
                assertThat(testerPrice).isNull()
            }
        }
    }

    @Test
    fun `check brand order sync works correctly with cursor pagination`() {
        // Disable event consumption to simulate event delay, and confirm order puller will populate products.
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)
        try {
            val product1 = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            val product2 = brandShopifyIntegrationTestHelper.seedFaireProduct(
                brandToken = brandsPosTester.brandToken,
                options = listOf(
                    FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 1"))),
                    FaireProductOptionSeed(variations = listOf(ProductVariation(name = "Color", value_ = "Color 2"))),
                ),
            )

            val order1 = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productToken = product1.token,
                            productOptionToken = product1.options[0].token,
                        ),
                    ),
                ),
            )
            val order2 = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productToken = product2.token,
                            productOptionToken = product2.options[1].token,
                        ),
                    ),
                ),
            )

            assertNoOrdersHaveBeenPersisted()
            assertNoProductsHaveBeenPersisted()

            faireBrandOrderPullerJobHandler.handle(job)
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                val brandOrders = session.createYawnCriteria(DbFaireBrandOrderTable).list().map { it.token }
                assertThat(brandOrders).containsExactlyInAnyOrder(order1.token!!.toToken(), order2.token!!.toToken())

                val brandProducts = session.createYawnCriteria(DbFaireBrandProductTable).list().map { it.token }
                assertThat(brandProducts).containsExactlyInAnyOrder(product1.token!!.toToken(), product2.token!!.toToken())

                val productOptions = session.createYawnCriteria(DbFaireBrandProductOptionTable).list().map { it.token }
                assertThat(productOptions).containsExactlyInAnyOrder(
                    product1.options[0].token!!.toToken(),
                    product2.options[1].token!!.toToken(),
                )
            }
        } finally {
            eventBus.setEventConsumptionPaused<ProductEvent>(false)
            eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)
        }
    }

    @Test
    fun `getting brand orders performs pagination`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val brandOrderTokens = mutableListOf<String>()
        repeat(3 * pageSize.toInt()) {
            val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productToken = faireProduct.token,
                            productOptionToken = faireProduct.options[0].token,
                            quantity = 42,
                            brandPriceCents = 420,
                        ),
                    ),
                    state = BrandOrder.State.PROCESSING,
                    processingAt = clock.currentTimeMillis(),
                ),
            ).token!!

            brandOrderTokens.add(brandOrderToken)
        }
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        brandFaireInternalClient.failOnPage = 2
        faireBrandOrderPullerJobHandler.handle(job)
        assertDbFaireBrandOrderCountIs(pageSize)

        brandFaireInternalClient.failOnPage = null
        faireBrandOrderPullerJobHandler.handle(job)
        assertDbFaireBrandOrderCountIs(3 * pageSize)
    }

    @Test
    fun `getting brand orders correctly performs pagination with cursor`() {
        val faireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val brandOrderTokens = mutableListOf<String>()
        repeat(3 * pageSize.toInt()) {
            val brandOrderToken = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(
                        InternalOrderItem(
                            productToken = faireProduct.token,
                            productOptionToken = faireProduct.options[0].token,
                            quantity = 42,
                            brandPriceCents = 420,
                        ),
                    ),
                    state = BrandOrder.State.PROCESSING,
                    processingAt = clock.currentTimeMillis(),
                ),
            ).token!!

            brandOrderTokens.add(brandOrderToken)
        }
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandsPosTester.brandToken))

        brandFaireInternalClient.failOnPage = 2
        faireBrandOrderPullerJobHandler.handle(job)
        assertDbFaireBrandOrderCountIs(pageSize)

        brandFaireInternalClient.failOnPage = null
        faireBrandOrderPullerJobHandler.handle(job)
        assertDbFaireBrandOrderCountIs(3 * pageSize)
    }

    private fun assertNoOrdersHaveBeenPersisted() {
        assertDbFaireBrandOrderCountIs(0)
    }

    private fun assertNoProductsHaveBeenPersisted() {
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandProductTable).rowCount()
            },
        ).isEqualTo(0)
    }

    private fun assertDbFaireBrandOrderCountIs(count: Long) {
        assertThat(
            transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
                session.createYawnCriteria(DbFaireBrandOrderTable).rowCount()
            },
        ).isEqualTo(count)
    }

    private fun assertDbFaireBrandOrderFaireUpdatedAtIs(token: Token<BRAND_ORDER>, updatedAt: DateTime) {
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = session.createYawnCriteria(DbFaireBrandOrderTable) { orders ->
                addEq(orders.token, token)
            }.uniqueResult()!!
            assertThat(dbOrder.faire_updated_at).isEqualTo(updatedAt.toJavaInstant())
        }
    }

    private fun getTimestampIterator(): TimestampIterator? {
        return timestampIteratorTestHelper.getTimestampIterator(job, FaireBrandOrderPullerConfig.uniqueIdentifierName)
    }
}
