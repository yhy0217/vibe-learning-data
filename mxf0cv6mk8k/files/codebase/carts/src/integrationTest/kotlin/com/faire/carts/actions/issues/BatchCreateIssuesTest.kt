package com.faire.carts.actions.issues

import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItemIssues
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.getSingleRemovedCartItem
import com.faire.carts.issues.CartItemIssueLookupScope
import com.faire.carts.issues.CartItemIssueTriggerSource
import com.faire.carts.issues.RecalculateCartItemIssueEventMetric
import com.faire.carts.issues.RecalculateCartItemIssuesEvent
import com.faire.carts.issues.RecalculateCartItemIssuesEventBatchConsumer.Companion.DUPLICATES_IGNORED
import com.faire.carts.issues.RecalculateCartItemIssuesEventBatchConsumer.Companion.EVENTS_FAILED
import com.faire.carts.issues.RecalculateCartItemIssuesEventBatchConsumer.Companion.EVENTS_RETRIED
import com.faire.carts.issues.RecalculateCartItemIssuesEventBatchConsumer.Companion.MAX_RETRIES_ERROR_LABEL
import com.faire.carts.issues.RecalculateCartItemIssuesEventBatchConsumer.Companion.TIMEOUT_ERROR_LABEL
import com.faire.carts.metrics.CartItemIssuePipelineMetric
import com.faire.carts.metrics.CartItemIssuePipelineStage
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.metrics.FakeMetricsClient
import com.faire.persistence.TestDbFailureQueryInterceptor
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.queryinterceptor.QueryInterceptor
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.CartItemV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.INSUFFICIENT_STOCK
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.TransactionException
import org.hibernate.exception.ConstraintViolationException
import org.hibernate.exception.GenericJDBCException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.postgresql.util.PSQLException
import org.postgresql.util.PSQLState
import java.sql.SQLException
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BatchCreateIssuesTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var testDbFailureQueryInterceptor: TestDbFailureQueryInterceptor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer: FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOptions: List<ProductOptionEvent>
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var prePack: ProductCollectionEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        val productOptionsPair = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
                ProductVariation("size", "L", type = ProductVariationType.SIZE),
                ProductVariation("size", "XL", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )
        product = productOptionsPair.first
        productOptions = listOf(
            productOptionsPair.second.getOption("S"),
            productOptionsPair.second.getOption("M"),
            productOptionsPair.second.getOption("L"),
            productOptionsPair.second.getOption("XL"),
        )

        prePack = prePackTestUtils.make1221PrePackFrom4OptionProduct(
            product,
            productOptions.getOption("S"),
            productOptions.getOption("M"),
            productOptions.getOption("L"),
            productOptions.getOption("XL"),
        )

        // wait to process RecalculateCartItemIssuesEvent events until manually triggered so we can control the batches
        eventBus.setEventConsumptionPaused<RecalculateCartItemIssuesEvent>(true)
    }

    @Test
    @RunJobs
    fun `prepack gets issue if options out of stock`() {
        val result = retailerUser.addPrePackToCart(prePack.token, 1L)
        assertThat(result.getSingleCartItem().issues).isEmpty()

        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("S"), InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("L"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("XL"), InventoryQuantity.Quantity(0))

        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()

        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, result.token!!.toToken())

            assertThat(dbCartItemIssues.map { it.reason }).hasSize(4).allMatch { it == PRODUCT_OUT_OF_STOCK }
            assertThat(dbCartItemIssues.map { it.suggestedQuantity }).containsOnlyNulls()
        }
    }

    @Test
    @RunJobs
    fun `prepack gets a per-size issue if options out of stock when the pack-level stock setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014, false)
        val result = retailerUser.addPrePackToCart(prePack.token, 1L)

        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("S"), InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("L"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("XL"), InventoryQuantity.Quantity(0))

        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()

        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, result.token!!.toToken())

            assertThat(dbCartItemIssues.map { it.reason }).allMatch { it == INSUFFICIENT_STOCK }
            assertThat(dbCartItemIssues.map { it.suggestedQuantity }).containsExactlyInAnyOrder(0, 0, 1, 1)
        }
    }

    @Test
    @RunJobs
    fun `one size running short puts the pack-level issue on every size, and restocking it clears them`() {
        val result = retailerUser.addPrePackToCart(prePack.token, 2L)

        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(2))
        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()

        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, result.token!!.toToken())

            assertThat(dbCartItemIssues.map { it.reason })
                .containsExactly(INSUFFICIENT_STOCK, INSUFFICIENT_STOCK, INSUFFICIENT_STOCK, INSUFFICIENT_STOCK)
            assertThat(dbCartItemIssues.map { it.suggestedQuantity }).containsExactly(1, 1, 1, 1)
        }

        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(4))
        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()

        transactor.callPrimaryReadOnly { session ->
            assertThat(CartItemIssueQueries.getCartItemIssuesByCartToken(session, result.token!!.toToken())).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `a sales-paused size and the rest of its pack all get an out-of-stock issue`() {
        val result = retailerUser.addPrePackToCart(prePack.token, 1L)

        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("S"), InventoryQuantity.Quantity(0))
        testSetupHelper.updateProductOption(productOptions.getOption("S").token) { event ->
            event.copy(state = Product.State.SALES_PAUSED)
        }
        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()

        transactor.callPrimaryReadOnly { session ->
            val issuesByOption = CartItemIssueQueries.getCartItemIssuesByCartToken(session, result.token!!.toToken())
                .associate { it.cartItem.productOptionToken to (it.reason to it.suggestedQuantity) }

            assertThat(issuesByOption).containsExactlyInAnyOrderEntriesOf(
                productOptions.associate { it.token to (PRODUCT_OUT_OF_STOCK to null) },
            )
        }
    }

    @Test
    @RunJobs
    fun `multiple issues for same item get deduped`() {
        val brand = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val option1 = testSetupHelper.createProductOption(productToken = p1.token)
        retailerUser.addToCart(p1, option1)

        testSetupHelper.setProductOptionAvailableQuantity(option1, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(option1, InventoryQuantity.Quantity(100))
        testSetupHelper.setProductOptionAvailableQuantity(option1, InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(option1, InventoryQuantity.Quantity(1000))

        testSetupHelper.updateProductOption(option1.token) { event ->
            event.copy(
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(12_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(24_00L, CurrencyUnit.USD),
                    ),
                ),
            )
        }
        testSetupHelper.updateProductOption(option1.token) { event ->
            event.copy(
                prices = option1.prices,
            )
        }

        assertThatMetric(RecalculateCartItemIssueEventMetric)
            .withLabels(
                RecalculateCartItemIssueEventMetric.Labels.ENTITY_NAME withValue "PRODUCT_OPTION",
            )
            .hasCountOf(6)

        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()

        // should be deduping by item
        assertThat(metricsClient.getCounterValueByIdentifier(DUPLICATES_IGNORED)).isEqualTo(5.0)
        assertMixedProcessedItemShare(CartItemIssueTriggerSource.PRICE, 2.0 / 6)
        assertMixedProcessedItemShare(CartItemIssueTriggerSource.INVENTORY, 4.0 / 6)

        val cartItem = retailerUser.getCart().getSingleCartItem()
        assertThat(cartItem.issues).isEmpty()
    }

    private fun assertMixedProcessedItemShare(source: CartItemIssueTriggerSource, expected: Double) {
        assertThatMetric(CartItemIssuePipelineMetric)
            .withLabels(
                CartItemIssuePipelineMetric.Labels.STAGE withValue CartItemIssuePipelineStage.PROCESSED_ITEM,
                CartItemIssuePipelineMetric.Labels.BATCH_SOURCE withValue CartItemIssueTriggerSource.MIXED,
                CartItemIssuePipelineMetric.Labels.SOURCE withValue source,
                CartItemIssuePipelineMetric.Labels.SCOPE withValue CartItemIssueLookupScope.DIRECT_OPTION,
            )
            .hasCountOf(expected)
    }

    @Test
    @RunJobs
    fun `entity update triggered multiple events are recorded`() {
        val retailerUser2 = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val option1 = testSetupHelper.createProductOption(productToken = p1.token)
        retailerUser.addToCart(p1, option1)
        retailerUser2.addToCart(p1, option1)

        testSetupHelper.setProductOptionAvailableQuantity(option1, InventoryQuantity.Quantity(0))
        assertThatMetric(RecalculateCartItemIssueEventMetric)
            .withLabels(
                RecalculateCartItemIssueEventMetric.Labels.ENTITY_NAME withValue "PRODUCT_OPTION",
            )
            .hasCountOf(1)
    }

    @Test
    @RunJobs
    fun `continued errors cause retries until max_retries hit`() {
        val result = retailerUser.addPrePackToCart(prePack.token, 1L)
        assertThat(result.getSingleCartItem().issues).isEmpty()

        // create issue events
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("S"), InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("L"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("XL"), InventoryQuantity.Quantity(0))

        // fail indefinitely
        testDbFailureQueryInterceptor.maybeBuildThrowable = { beforeRunParams ->
            if (isCartQuery(beforeRunParams)) {
                ConstraintViolationException(
                    "Fake constraint failure",
                    SQLException(),
                    "FAKE_CONSTRAINT",
                )
            } else {
                null
            }
        }

        // process events - should trigger max_retries
        eventBus.setEventConsumptionPaused<RecalculateCartItemIssuesEvent>(false)

        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_FAILED, listOf(MAX_RETRIES_ERROR_LABEL))).isEqualTo(4.0)
        // using greater than as we seem to get somewhat more than expected - possible testMetric synchronization issue?
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_RETRIED)).isEqualTo(12.0)
        assertThat(TestErrorAppender.takeLastMessagesContaining("Max retries reached")).hasSize(1)

        // issues are not created
        testDbFailureQueryInterceptor.maybeBuildThrowable = null
        val cartItem = retailerUser.getCart().getSingleRemovedCartItem()
        assertThat(cartItem.issues).isEmpty()
    }

    @Test
    @RunJobs
    fun `transient failures while processing events have no retry cap`() {
        val result = retailerUser.addPrePackToCart(prePack.token, 1L)
        assertThat(result.getSingleCartItem().issues).isEmpty()

        // create issue events
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("S"), InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("L"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("XL"), InventoryQuantity.Quantity(0))

        var countToFail = 100
        // fail 100 time transiently
        testDbFailureQueryInterceptor.maybeBuildThrowable = { beforeRunParams ->
            if (isCartQuery(beforeRunParams) && countToFail > 0) {
                countToFail -= 1
                GenericJDBCException("Unable to acquire JDBC Connection", SQLException())
            } else {
                null
            }
        }

        // process events - should fail 100 times, requeuing indefinitely until success due to transient failure
        eventBus.setEventConsumptionPaused<RecalculateCartItemIssuesEvent>(false)

        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_FAILED)).isEqualTo(0.0)
        // 100 failures of batches of 4 events = 400 failures
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_RETRIED)).isEqualTo(400.0)

        // issues are created in the end
        testDbFailureQueryInterceptor.maybeBuildThrowable = null

        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, result.token!!.toToken())
            assertThat(dbCartItemIssues.map { it.reason }).allMatch { it == PRODUCT_OUT_OF_STOCK }
            assertThat(dbCartItemIssues.map { it.suggestedQuantity }).containsOnlyNulls()
        }
    }

    @ParameterizedTest
    @RunJobs
    @MethodSource("dbContentionExceptions")
    fun `batches that fail due to Db contention are split and retried`(dbContentionException: Throwable) {
        // create 202 issues
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        for (i in (1..202)) {
            testSetupHelper.createProductOption(productToken = p1.token, token = "po_$i".toToken())
        }
        val updateCartResponse = retailerUser.updateCart(
            (1..202).map { i ->
                CartItemV2(
                    productOptionToken = "po_$i",
                    quantity = 10L,
                )
            },
        )

        // Delete product to create issues for every option
        testSetupHelper.updateProduct(p1.token) { event ->
            event.copy(state = Product.State.DELETED, lifecycleState = Product.LifecycleState.SOFT_DELETED)
        }

        // fail large queries with contention
        testDbFailureQueryInterceptor.maybeBuildThrowable = { beforeRunParams ->
            if (isCartQuery(beforeRunParams) && beforeRunParams.parameters.size >= 100) {
                dbContentionException
            } else {
                null
            }
        }

        // process events
        eventBus.setEventConsumptionPaused<RecalculateCartItemIssuesEvent>(false)

        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_FAILED)).isEqualTo(0.0)
        // batch should fail, split into 2x101 batches, fail, split into size 50 batches, and succeed
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_RETRIED)).isEqualTo(202.0 * 2)

        // issues are created in the end
        testDbFailureQueryInterceptor.maybeBuildThrowable = null

        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, updateCartResponse.token!!.toToken())
            assertThat(dbCartItemIssues.map { it.reason }).allMatch { it == CartItemIssue.Reason.PRODUCT_DEACTIVATED }
        }
    }

    @Test
    @RunJobs
    fun `batches that continually fail due to Db contention eventually hit max_retries`() {
        // create 202 issues
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        for (i in (1..202)) {
            testSetupHelper.createProductOption(productToken = p1.token, token = "po_$i".toToken())
        }
        retailerUser.updateCart(
            (1..202).map { i ->
                CartItemV2(
                    productOptionToken = "po_$i",
                    quantity = 10L,
                )
            },
        )

        // Delete product to cause issues
        testSetupHelper.updateProduct(p1.token) { event ->
            event.copy(state = Product.State.DELETED, lifecycleState = Product.LifecycleState.SOFT_DELETED)
        }
        assertThat(retailerUser.getCart().getAllCartItemIssues()).isEmpty()

        // fail large queries with contention
        testDbFailureQueryInterceptor.maybeBuildThrowable = { beforeRunParams ->
            if (isCartQuery(beforeRunParams)) {
                PSQLException(
                    "ERROR: restart transaction: TransactionRetryWithProtoRefreshError: TransactionRetryError:" +
                        " retry txn (RETRY_SERIALIZABLE - failed preemptive refresh due to a conflict: committed value ...",
                    PSQLState.SERIALIZATION_FAILURE,
                )
            } else {
                null
            }
        }

        // process events
        eventBus.setEventConsumptionPaused<RecalculateCartItemIssuesEvent>(false)

        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_FAILED, listOf(MAX_RETRIES_ERROR_LABEL))).isEqualTo(202.0)
        // 2 splits with "free" retry, 3 regular attempts, 2 of which retry, third fails with max_reetries
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_RETRIED)).isEqualTo(202.0 * 5)
        assertThat(TestErrorAppender.takeLastMessagesContaining("Max retries reached")).hasSize(1)

        // issues are not created
        testDbFailureQueryInterceptor.maybeBuildThrowable = null

        val cartItems = retailerUser.getCart().getAllCartItems()
        assertThat(cartItems.flatMap { it.issues }).isEmpty()
    }

    @Test
    @RunJobs
    fun `transient failing events eventually hit time based expiration`() {
        val result = retailerUser.addPrePackToCart(prePack.token, 1L)
        assertThat(result.getSingleCartItem().issues).isEmpty()

        // create issue events
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("S"), InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("L"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("XL"), InventoryQuantity.Quantity(0))

        // fail transiently indefinitely
        testDbFailureQueryInterceptor.maybeBuildThrowable = { beforeRunParams ->
            if (isCartQuery(beforeRunParams)) {
                GenericJDBCException("Unable to acquire JDBC Connection", SQLException())
            } else {
                null
            }
        }

        // fail first 10 batches
        repeat(10) {
            eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()
        }
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_FAILED)).isEqualTo(0.0)
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_RETRIED)).isGreaterThanOrEqualTo(40.0)

        // still within 24h timeout, so continues to retry
        clock.advance(2, TimeUnit.HOURS)
        repeat(10) {
            eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()
        }
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_FAILED)).isEqualTo(0.0)
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_RETRIED)).isGreaterThanOrEqualTo(80.0)

        // more than full day since original queue triggers timeout
        clock.advance(23, TimeUnit.HOURS)
        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()
        assertThat(metricsClient.getCounterValueByIdentifier(EVENTS_FAILED, listOf(TIMEOUT_ERROR_LABEL))).isEqualTo(4.0)
        assertThat(TestErrorAppender.takeLastMessagesContaining("Timeout reached for events")).hasSize(1)

        // issues are not created
        testDbFailureQueryInterceptor.maybeBuildThrowable = null
        val cartItem = retailerUser.getCart().getSingleRemovedCartItem()
        assertThat(cartItem.issues).isEmpty()
    }

    @Test
    @RunJobs
    fun `handle missing product options`() {
        val result = retailerUser.addPrePackToCart(prePack.token, 1L)
        assertThat(result.getSingleCartItem().issues).isEmpty()

        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("S"), InventoryQuantity.Quantity(0))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("M"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("L"), InventoryQuantity.Quantity(1))
        testSetupHelper.setProductOptionAvailableQuantity(productOptions.getOption("XL"), InventoryQuantity.Quantity(0))

        deleteProductOptionFromProductCollection()

        eventBus.flushUnconsumedEventsInBatch<RecalculateCartItemIssuesEvent>()

        val warningLog = TestWarningAppender.takeLastMessageContaining("Creating cartItemIssues failed")
        assertThat(warningLog).isNull()

        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, result.token!!.toToken())

            assertThat(dbCartItemIssues.map { it.reason })
                .allMatch { it == PRODUCT_OUT_OF_STOCK }
            assertThat(dbCartItemIssues.map { it.suggestedQuantity }).containsOnlyNulls()
        }
    }

    private fun isCartQuery(beforeRunParams: QueryInterceptor.BeforeQueryRunParam): Boolean {
        return beforeRunParams.originalSql.contains("cart_items")
    }

    private fun List<ProductOptionEvent>.getOption(size: String): ProductOptionEvent {
        return single {
            it.variationFieldsByLocale.getValue(LocaleKey.ENGLISH) == VariationFields(styleName = "", styleGroupName = size)
        }
    }

    private fun deleteProductOptionFromProductCollection() {
        val productOption = productOptions.first()

        transactor.callPrimary { session ->
            // Force deleting the product option to simulate replication delay
            session.withoutIndexChecking {
                val dbProductOption = session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                    addEq(productOptions.token, productOption.token)
                }.uniqueResult()!!
                for (price in dbProductOption.prices) {
                    session.delete(price)
                }
                for (variation in dbProductOption.variations) {
                    session.delete(variation)
                }
                val dbProductOptionLocalizedVariationFields = session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { localizedVariationFields ->
                    addEq(localizedVariationFields.cid.productOptionToken, dbProductOption.token)
                }.list()
                for (dbProductOptionLocalizedVariationField in dbProductOptionLocalizedVariationFields) {
                    session.delete(dbProductOptionLocalizedVariationField)
                }
                session.delete(dbProductOption)
                val dbProductOptionFlattened = session.createYawnCriteria(DbProductOptionFlattenedTable) { productOptionsFlattened ->
                    addEq(productOptionsFlattened.token, productOption.token)
                }.uniqueResult()!!
                session.delete(dbProductOptionFlattened)
            }
        }

        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductOptionEventPayload(productOption)
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(product)
    }

    companion object {
        @JvmStatic
        fun dbContentionExceptions(): List<Throwable> {
            return listOf(
                // will get wrapped by hibernate into a LockAcquisitionException
                PSQLException(
                    "ERROR: restart transaction: TransactionRetryWithProtoRefreshError: TransactionRetryError:" +
                        " retry txn (RETRY_SERIALIZABLE - failed preemptive refresh due to a conflict: committed value ...",
                    PSQLState.SERIALIZATION_FAILURE,
                ),
                // sometimes in Prod serialization errors get wrapped in TransactionExceptions instead, I don't know why
                TransactionException(
                    "Unable to commit against JDBC Connection",
                    PSQLException(
                        "ERROR: restart transaction: TransactionRetryWithProtoRefreshError: TransactionRetryError:" +
                            " retry txn (RETRY_SERIALIZABLE - failed preemptive refresh due to a conflict: committed value ...",
                        PSQLState.SERIALIZATION_FAILURE,
                    ),
                ),
            )
        }
    }
}
