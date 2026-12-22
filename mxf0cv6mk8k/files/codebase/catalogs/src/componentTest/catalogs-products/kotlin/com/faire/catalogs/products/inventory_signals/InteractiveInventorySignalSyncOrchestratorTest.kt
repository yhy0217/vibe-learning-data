package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransitionTable
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.catalogs.products.inventory_signals.metrics.InventorySignalInlineRecomputeMetric
import com.faire.catalogs.products.inventory_signals.metrics.InventorySignalInlineRecomputeMetric.Outcome
import com.faire.catalogs.products.inventory_signals.service.InteractiveInventorySignalSyncOrchestrator
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.Clock
import com.faire.deadline.DeadlineProvider
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedBy
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

private const val UNITS_SOLD = 30L
private const val AVAILABLE_UNITS = 10L
private const val DEFAULT_LEAD_TIME_DAYS = 14
private const val TRAILING_IN_STOCK_AVAILABLE_UNITS = 20L
private const val FORECAST_TABLE_NAME = "shared.option_weekly_demand_forecast"
private const val FORECAST_PARTITION_KEY = "product_option_token"
private const val FORECAST_WEEK_COUNT = 20
private const val SLOW_WEEKLY_UNITS = 3.5
private const val FAST_WEEKLY_UNITS = 70.0

private object InteractiveInventorySignalSyncOrchestratorTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

/**
 * Component tests for [InteractiveInventorySignalSyncOrchestrator] covering gate outcomes, the
 * happy path, threshold-boundary behavior, and idempotent re-invocation.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class InteractiveInventorySignalSyncOrchestratorTest {

    @MiskTestModule
    private val module = InteractiveInventorySignalSyncOrchestratorTestModule

    @Inject
    private lateinit var dbInventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var sut: InteractiveInventorySignalSyncOrchestrator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var shadowRecorder: InventoryDaysOfSupplyShadowKinesisRecorder

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var deadlineProvider: DeadlineProvider

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionToken1: Token<PRODUCT_OPTION>
    private lateinit var optionToken2: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()

        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "Small")
            .addProductOptionVariant("Size", "Large")
            .setAvailableUnits(10L)
            .build(brand)

        productToken = product.token!!.toToken()
        optionToken1 = product.options[0].token!!.toToken()
        optionToken2 = product.options[1].token!!.toToken()

        settingsMutator.writeSingleValue(
            ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES,
            listOf(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT, Product.CreatedWith.BULK_PRODUCT_EDITOR),
        )
    }

    private fun defaultSource(
        createdWith: Product.CreatedWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
    ): ProductCreationSource = ProductCreationSource(
        createdBy = CreatedBy.BRAND,
        createdByUserToken = null,
        createdWith = createdWith,
    )

    private fun loadOptionRows() = transactor.callPrimaryReadOnly { session ->
        ProductOptionInventorySignalsQueries.findByTokens(session, setOf(optionToken1, optionToken2))
    }

    private fun loadProductRow() = transactor.callPrimaryReadOnly { session ->
        ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)
    }

    @Test
    fun `maybeRecomputeAfterCommit records inventory alert transition when inline recompute moves to out of stock`() {
        val outOfStockProduct = productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).millis)
            .build(brand)
        val outOfStockProductToken = outOfStockProduct.token!!.toToken<PRODUCT>()
        val outOfStockOption = outOfStockProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            val existing = ProductInventorySignalsQueries.findByTokenOrNull(session, outOfStockProductToken)
            if (existing != null) {
                existing.updateInventorySignals(
                    inventoryStatus = ProductInventoryStatus.IN_STOCK,
                    isSellingFast = existing.isSellingFast,
                )
                session.update(existing)
            } else {
                dbInventorySignalsFactory.create(
                    session = session,
                    productToken = outOfStockProductToken,
                    inventoryStatus = ProductInventoryStatus.IN_STOCK,
                )
            }
        }

        val applied = sut.maybeRecomputeAfterCommit(
            productToken = outOfStockProductToken,
            touchedOptionTokens = setOf(outOfStockOption),
            changeSource = defaultSource(),
        )

        assertThat(applied).isTrue()
        val transitions = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbProductInventoryStatusTransitionTable) { transitions ->
                addEq(transitions.productToken, outOfStockProductToken)
            }.list()
        }
        assertThat(transitions).hasSize(1)
        with(transitions.single()) {
            assertThat(fromStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
            assertThat(toStatus).isEqualTo(ProductInventoryStatus.OUT_OF_STOCK)
        }
    }

    @Test
    fun `maybeRecomputeAfterCommit writes option and product signal rows when all gates pass`() {
        val source = defaultSource()

        val applied = sut.maybeRecomputeAfterCommit(
            productToken = productToken,
            touchedOptionTokens = setOf(optionToken1, optionToken2),
            changeSource = source,
        )

        assertThat(applied).isTrue()
        val optionRows = loadOptionRows()
        assertThat(optionRows).hasSize(2)
        assertThat(optionRows.map { it.token }).containsExactlyInAnyOrder(optionToken1, optionToken2)
        assertThat(optionRows.map { it.inventoryStatus })
            .containsOnly(ProductOptionInventoryStatus.IN_STOCK)

        val productRow = loadProductRow()!!
        assertThat(productRow.inventoryStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `maybeRecomputeAfterCommit skips when source is not whitelisted`() {
        // Whitelist does not include EXTERNAL_API_V2
        settingsMutator.writeSingleValue(
            ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES,
            listOf(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT),
        )

        val source = defaultSource(Product.CreatedWith.EXTERNAL_API_V2)

        val applied = sut.maybeRecomputeAfterCommit(
            productToken = productToken,
            touchedOptionTokens = setOf(optionToken1, optionToken2),
            changeSource = source,
        )

        assertThat(applied).isFalse()
        assertThat(loadOptionRows()).isEmpty()
        assertThat(loadProductRow()).isNull()
    }

    @Test
    fun `maybeRecomputeAfterCommit skips when touched option count exceeds bulk threshold`() {
        // Threshold of 1 means 2 tokens exceeds the limit
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD, 1)

        val source = defaultSource()

        val applied = sut.maybeRecomputeAfterCommit(
            productToken = productToken,
            touchedOptionTokens = setOf(optionToken1, optionToken2),
            changeSource = source,
        )

        assertThat(applied).isFalse()
        assertThat(loadOptionRows()).isEmpty()
        assertThat(loadProductRow()).isNull()
    }

    @Test
    fun `maybeRecomputeAfterCommit passes at exactly the bulk threshold (strict greater-than gate)`() {
        // Threshold equal to touched-count must pass — the gate uses `>` (not `>=`).
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD, 2)

        val source = defaultSource()

        val applied = sut.maybeRecomputeAfterCommit(
            productToken = productToken,
            touchedOptionTokens = setOf(optionToken1, optionToken2),
            changeSource = source,
        )

        assertThat(applied).isTrue()
        assertThat(loadOptionRows()).hasSize(2)
        assertThat(loadProductRow()).isNotNull()
    }

    @Test
    fun `maybeRecomputeAfterCommit skips with SKIPPED_SOURCE when changeSource is null`() {
        val applied = sut.maybeRecomputeAfterCommit(
            productToken = productToken,
            touchedOptionTokens = setOf(optionToken1, optionToken2),
            changeSource = null,
        )

        assertThat(applied).isFalse()
        assertThat(loadOptionRows()).isEmpty()
        assertThat(loadProductRow()).isNull()
    }

    @Test
    fun `maybeRecomputeAfterCommit skips with SKIPPED_DEADLINE when the request deadline has already passed`() {
        deadlineProvider.set(clock.currentInstant().minusSeconds(1))
        val applied = try {
            sut.maybeRecomputeAfterCommit(
                productToken = productToken,
                touchedOptionTokens = setOf(optionToken1, optionToken2),
                changeSource = defaultSource(),
            )
        } finally {
            deadlineProvider.remove()
        }

        assertThat(applied).isFalse()
        assertThat(loadOptionRows()).isEmpty()
        assertThat(loadProductRow()).isNull()
        assertThatMetric(InventorySignalInlineRecomputeMetric)
            .withLabels(InventorySignalInlineRecomputeMetric.Labels.OUTCOME withValue Outcome.SKIPPED_DEADLINE)
            .hasCountOf(1)
        assertThatMetric(InventorySignalInlineRecomputeMetric)
            .withLabels(InventorySignalInlineRecomputeMetric.Labels.OUTCOME withValue Outcome.FAILED)
            .recordedNoMetrics()
    }

    @Test
    fun `maybeRecomputeAfterCommit is idempotent when called twice with the same touched tokens`() {
        val source = defaultSource()
        val touchedTokens = setOf(optionToken1, optionToken2)

        // First call — writes the signal rows
        sut.maybeRecomputeAfterCommit(
            productToken = productToken,
            touchedOptionTokens = touchedTokens,
            changeSource = source,
        )

        val optionRowsAfterFirst = loadOptionRows()
        assertThat(optionRowsAfterFirst).hasSize(2)
        val productRowAfterFirst = loadProductRow()!!

        // Second call — skip-if-unchanged guards absorb the re-invocation; row content unchanged
        sut.maybeRecomputeAfterCommit(
            productToken = productToken,
            touchedOptionTokens = touchedTokens,
            changeSource = source,
        )

        val optionRowsAfterSecond = loadOptionRows()
        assertThat(optionRowsAfterSecond).hasSize(2)
        assertThat(optionRowsAfterSecond.map { it.token })
            .containsExactlyInAnyOrder(optionToken1, optionToken2)
        assertThat(optionRowsAfterSecond.map { it.inventoryStatus })
            .containsExactlyInAnyOrderElementsOf(optionRowsAfterFirst.map { it.inventoryStatus })

        val productRowAfterSecond = loadProductRow()!!
        assertThat(productRowAfterSecond.inventoryStatus).isEqualTo(productRowAfterFirst.inventoryStatus)
        assertThat(productRowAfterSecond.isSellingFast).isEqualTo(productRowAfterFirst.isSellingFast)
    }

    @Test
    fun `maybeRecomputeAfterCommit records one shadow row when killswitch is on and sample rate is 1_0`() {
        val (eligibleProductToken, eligibleOptionToken) = buildEligibleOption()
        enableShadowSampling()
        kinesisFirehoseClient.reset()

        sut.maybeRecomputeAfterCommit(
            productToken = eligibleProductToken,
            touchedOptionTokens = setOf(eligibleOptionToken),
            changeSource = defaultSource(),
        )
        shadowRecorder.flush().join()

        val records = loadShadowRecords()
        assertThat(records).hasSize(1)
        with(records.single()) {
            assertThat(productOptionToken).isEqualTo(eligibleOptionToken.id)
            assertThat(productToken).isEqualTo(eligibleProductToken.id)
            assertThat(lowStockLeadTimeDays).isEqualTo(DEFAULT_LEAD_TIME_DAYS)
            assertThat(existingStatus).isEqualTo(loadOptionStatus(eligibleOptionToken))
        }
    }

    @Test
    fun `maybeRecomputeAfterCommit does not record a shadow row when the killswitch is off`() {
        val (eligibleProductToken, eligibleOptionToken) = buildEligibleOption()
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817, false)
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE, 1.0)
        kinesisFirehoseClient.reset()

        sut.maybeRecomputeAfterCommit(
            productToken = eligibleProductToken,
            touchedOptionTokens = setOf(eligibleOptionToken),
            changeSource = defaultSource(),
        )
        shadowRecorder.flush().join()

        assertThat(loadShadowRecords()).isEmpty()
        assertThat(loadOptionStatus(eligibleOptionToken)).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `maybeRecomputeAfterCommit takes the forecast's IN_STOCK over the trailing rule's LOW_STOCK`() {
        val (eligibleProductToken, eligibleOptionToken) = buildEligibleOption()
        seedForecast(eligibleOptionToken, weeklyUnits = SLOW_WEEKLY_UNITS)

        sut.maybeRecomputeAfterCommit(
            productToken = eligibleProductToken,
            touchedOptionTokens = setOf(eligibleOptionToken),
            changeSource = defaultSource(),
        )

        assertThat(loadOptionStatus(eligibleOptionToken)).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
        assertThat(loadProductStatus(eligibleProductToken)).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `maybeRecomputeAfterCommit flags LOW_STOCK from the forecast where the trailing rule would not`() {
        val (eligibleProductToken, eligibleOptionToken) = buildEligibleOption(availableUnits = TRAILING_IN_STOCK_AVAILABLE_UNITS)
        seedForecast(eligibleOptionToken, weeklyUnits = FAST_WEEKLY_UNITS)

        sut.maybeRecomputeAfterCommit(
            productToken = eligibleProductToken,
            touchedOptionTokens = setOf(eligibleOptionToken),
            changeSource = defaultSource(),
        )

        assertThat(loadOptionStatus(eligibleOptionToken)).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        assertThat(loadProductStatus(eligibleProductToken)).isEqualTo(ProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `maybeRecomputeAfterCommit ignores a stored forecast and takes the trailing rule when the killswitch is off`() {
        val (eligibleProductToken, eligibleOptionToken) = buildEligibleOption()
        seedForecast(eligibleOptionToken, weeklyUnits = SLOW_WEEKLY_UNITS)
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817, false)

        sut.maybeRecomputeAfterCommit(
            productToken = eligibleProductToken,
            touchedOptionTokens = setOf(eligibleOptionToken),
            changeSource = defaultSource(),
        )

        assertThat(loadOptionStatus(eligibleOptionToken)).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        assertThat(loadProductStatus(eligibleProductToken)).isEqualTo(ProductInventoryStatus.LOW_STOCK)
    }

    private fun enableShadowSampling() {
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817, true)
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE, 1.0)
    }

    private fun buildEligibleOption(availableUnits: Long = AVAILABLE_UNITS): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> {
        val product = productBuilderProvider.get().setAvailableUnits(availableUnits).build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        seedUnitsSold(optionToken)
        return product.token!!.toToken<PRODUCT>() to optionToken
    }

    private fun seedUnitsSold(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val existing = ProductOptionUnitsSoldQueries.findByTokenOrNull(session, optionToken)
            if (existing != null) {
                existing.unitsSold7d = UNITS_SOLD
                existing.unitsSold30d = UNITS_SOLD
                existing.unitsSold90d = UNITS_SOLD
                session.update(existing)
            } else {
                session.save(
                    DbCatalogProductOptionUnitsSold(
                        productOptionToken = optionToken,
                        unitsSold7d = UNITS_SOLD,
                        unitsSold30d = UNITS_SOLD,
                        unitsSold90d = UNITS_SOLD,
                    ),
                )
            }
        }
    }

    private fun seedForecast(optionToken: Token<PRODUCT_OPTION>, weeklyUnits: Double) {
        val currentWeekStart = LocalDate.ofInstant(clock.currentInstant(), ZoneOffset.UTC)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .toString()
        faireDynamoDBClient.createTable(FORECAST_TABLE_NAME, DynamoDBKeySchema(FORECAST_PARTITION_KEY))
        faireDynamoDBClient.putItem(
            tableName = FORECAST_TABLE_NAME,
            key = DynamoDBKey(FORECAST_PARTITION_KEY to optionToken.id),
            attributes = mapOf(
                "week_start" to currentWeekStart,
                "weekly_forecast_units" to List(FORECAST_WEEK_COUNT) { weeklyUnits }.joinToString(prefix = "[", postfix = "]"),
                "as_of_week" to currentWeekStart,
                "model_version" to "v1",
            ),
        )
    }

    private fun loadProductStatus(productToken: Token<PRODUCT>): ProductInventoryStatus {
        return transactor.callPrimaryReadOnly { session ->
            ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)
        }!!.inventoryStatus
    }

    private fun loadOptionStatus(optionToken: Token<PRODUCT_OPTION>): ProductOptionInventoryStatus {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionInventorySignalsQueries.findByTokenOrNull(session, optionToken)
        }!!.inventoryStatus
    }

    private fun loadShadowRecords(): List<InventoryDaysOfSupplyShadowRecord> {
        return kinesisFirehoseClient.getRecordsOrEmpty(INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME)
            .filterIsInstance<InventoryDaysOfSupplyShadowRecord>()
    }
}
