package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService.OptionInventorySignalInputs
import com.faire.catalogs.inventory.signals.service.InventoryStatusDecision
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionStatesData
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.inventory_signals.metrics.RecomputeOptionInventorySignalsMetric
import com.faire.catalogs.products.inventory_signals.service.ForecastShadowComparisonBuilder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.OptionForecastLoader
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.catalogs.products.sync.jobs.RecomputeOptionInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.DbEntity
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Instant
import java.time.LocalDate

private const val READ_EVENT = "forecast read"
private const val TRANSACTION_EVENT = "transaction"
private val FORECAST_WEEK_START = LocalDate.parse("2026-09-07")
private const val FORECAST_WEEKLY_UNITS = 10.0
private const val FORECAST_MODEL_VERSION = "v1"

@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class RecomputeOptionInventorySignalsJobHandlerTest {

    private val transactor: Transactor = mockk()
    private val writeSession: WriteSession = mockk(relaxed = true)
    private val computationService: InventorySignalComputationService = mockk(relaxed = true)
    private val settings: Settings = mockk()
    private val jobPublisher = NoopJobPublisher()

    private val productBrandAvailabilityManager = mockk<ProductBrandAvailabilityManager>()
    private val shadowComparisonBuilder: ForecastShadowComparisonBuilder = mockk()
    private val shadowRecorder: InventoryDaysOfSupplyShadowKinesisRecorder = mockk(relaxed = true)
    private val recorded: MutableList<InventoryDaysOfSupplyShadowRecord> = mutableListOf()
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader = mockk(relaxed = true)
    private val forecastLoader: OptionForecastLoader = mockk()
    private val events: MutableList<String> = mutableListOf()

    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val productToken = Token.generate<PRODUCT>()
    private val forecast = OptionWeeklyDemandForecast(
        firstWeekStart = FORECAST_WEEK_START,
        weeklyUnits = listOf(FORECAST_WEEKLY_UNITS),
        asOfWeek = FORECAST_WEEK_START,
        modelVersion = FORECAST_MODEL_VERSION,
    )

    private val persistedEntities: MutableList<DbEntity> = mutableListOf()

    private lateinit var handler: RecomputeOptionInventorySignalsJobHandler
    private lateinit var previousLogLevel: LogLevel

    @BeforeEach
    fun setUp() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        Logger.filterLogLevel = LogLevel.INFO
        TestInfoAppender.reset()

        mockkObject(ProductOptionQueries)
        mockkObject(ProductOptionUnitsSoldQueries)
        mockkObject(ProductOptionInventorySignalsQueries)

        every { ProductOptionUnitsSoldQueries.findByTokens(writeSession, setOf(optionToken)) } returns listOf()
        every { ProductOptionInventorySignalsQueries.findByTokenOrNull(writeSession, optionToken) } returns null
        every { settings.get(INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD) } returns 14.0
        every { combinedInventoryQuantityReader.getCombinedQuantitiesInSession(any(), any()) } returns mapOf()

        every { transactor.callPrimary<Any?>(any(), any()) } answers {
            events += TRANSACTION_EVENT
            secondArg<(WriteSession) -> Any?>().invoke(writeSession)
        }
        every { forecastLoader.load(any()) } answers {
            events += READ_EVENT
            firstArg<Collection<Token<PRODUCT_OPTION>>>().associateWith { null }
        }
        every { writeSession.save(any<DbEntity>()) } answers {
            val entity = firstArg<DbEntity>()
            persistedEntities += entity
            entity
        }
        every { writeSession.update(any<DbEntity>()) } answers {
            val entity = firstArg<DbEntity>()
            persistedEntities += entity
            entity
        }

        every { productBrandAvailabilityManager.computeOptionAvailability(any(), any(), any()) } returns IN_STOCK
        every { shadowComparisonBuilder.build(any()) } returns null
        every { shadowRecorder.addRecord(any()) } answers {
            recorded += firstArg<InventoryDaysOfSupplyShadowRecord>()
            null
        }
        handler = RecomputeOptionInventorySignalsJobHandler(
            transactor = transactor,
            computationService = computationService,
            settings = settings,
            jobPublisher = jobPublisher,
            productBrandAvailabilityManager = productBrandAvailabilityManager,
            shadowComparisonBuilder = shadowComparisonBuilder,
            shadowRecorder = shadowRecorder,
            optionInventorySignalRecomputer = OptionInventorySignalRecomputer(combinedInventoryQuantityReader),
            forecastLoader = forecastLoader,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(
            ProductOptionQueries,
            ProductOptionUnitsSoldQueries,
            ProductOptionInventorySignalsQueries,
        )
        Logger.filterLogLevel = previousLogLevel
        TestInfoAppender.reset()
    }

    @Test
    fun `handle writes option signal row on first invocation and publishes Maybe job`() {
        registerMockedOption(writeSession)
        every { computationService.decideInventoryStatus(any(), any(), any()) } returns
            trailingDecision(ProductOptionInventoryStatus.LOW_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns true

        val result = handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(persistedEntities).hasSize(1)
        with(persistedEntities.single() as DbCatalogProductOptionInventorySignals) {
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
            assertThat(isSellingFast).isTrue()
        }
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(productToken)))
        assertThatMetric(RecomputeOptionInventorySignalsMetric)
            .withLabels(RecomputeOptionInventorySignalsMetric.Labels.SKIP_IF_UNCHANGED withValue false)
            .hasCountOf(1)
        assertThat(TestInfoAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `handle reads the option's forecast before the transaction and hands it to the decision`() {
        registerMockedOption(writeSession)
        every { forecastLoader.load(listOf(optionToken)) } answers {
            events += READ_EVENT
            mapOf(optionToken to forecast)
        }
        every { computationService.decideInventoryStatus(any(), any(), forecast) } returns
            trailingDecision(ProductOptionInventoryStatus.LOW_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns false

        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        assertThat(events).containsExactly(READ_EVENT, TRANSACTION_EVENT)
        with(persistedEntities.single() as DbCatalogProductOptionInventorySignals) {
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        }
    }

    @Test
    fun `handle is no-op when option not found`() {
        every { ProductOptionQueries.findByTokenOrNull(writeSession, optionToken) } returns null
        assertThat(handler.handle(RecomputeOptionInventorySignalsJob(optionToken))).isEqualTo(JobRun.done())
        assertThat(persistedEntities).isEmpty()
    }

    @Test
    fun `handle is no-op when option is soft-deleted`() {
        registerMockedOption(writeSession, isDeleted = true)
        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))
        assertThat(persistedEntities).isEmpty()
    }

    @Test
    fun `handle is no-op when option has no parent product`() {
        registerMockedOption(writeSession, product = null)
        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))
        assertThat(persistedEntities).isEmpty()
    }

    @Test
    fun `handle does not publish Maybe job when option signal unchanged`() {
        registerMockedOption(writeSession)
        every { computationService.decideInventoryStatus(any(), any(), any()) } returns
            trailingDecision(ProductOptionInventoryStatus.IN_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns false

        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        // First call writes the row and publishes one Maybe-job (changed = true on first write).
        val firstSaved = persistedEntities.single() as DbCatalogProductOptionInventorySignals
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(productToken)))

        // Second call: existing row has the same (inventoryStatus, isSellingFast), so the writer
        // returns changed = false. No new save/update is recorded and no Maybe-job is published —
        // the self-heal path stays silent when nothing actually changed.
        every { ProductOptionInventorySignalsQueries.findByTokenOrNull(writeSession, optionToken) } returns firstSaved
        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        assertThat(persistedEntities).hasSize(1)
        // NoopJobPublisher.takePublishedJobs returns the cumulative list, so the second handle()
        // must not have added a second Maybe-job.
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>()).hasSize(1)
        assertThatMetric(RecomputeOptionInventorySignalsMetric)
            .withLabels(RecomputeOptionInventorySignalsMetric.Labels.SKIP_IF_UNCHANGED withValue false)
            .hasCountOf(1)
        assertThatMetric(RecomputeOptionInventorySignalsMetric)
            .withLabels(RecomputeOptionInventorySignalsMetric.Labels.SKIP_IF_UNCHANGED withValue true)
            .hasCountOf(1)
        assertThat(TestInfoAppender.takeMessages()).isEmpty()
    }

    @Test
    fun `handle marks the option out of stock when it is not currently orderable`() {
        registerMockedOption(writeSession)
        every {
            productBrandAvailabilityManager.computeOptionAvailability(any(), any(), any())
        } returns OUT_OF_STOCK
        // Mirrors the real rule, so a handler that stopped forwarding the availability verdict would
        // persist IN_STOCK here and fail the assertion.
        every { computationService.decideInventoryStatus(any(), any(), any()) } answers {
            trailingDecision(
                if (firstArg<OptionInventorySignalInputs>().isOrderable) {
                    ProductOptionInventoryStatus.IN_STOCK
                } else {
                    ProductOptionInventoryStatus.OUT_OF_STOCK
                },
            )
        }
        every { computationService.computeSellingFast(any(), any()) } returns false

        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        with(persistedEntities.single() as DbCatalogProductOptionInventorySignals) {
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.OUT_OF_STOCK)
        }
    }

    @Test
    fun `handle respects brand override when brand has set a threshold`() {
        registerMockedOption(writeSession, brandLowStockLeadTimeDays = 7)
        every {
            computationService.decideInventoryStatus(any(), lowStockLeadTimeDays = 7, forecast = any())
        } returns trailingDecision(ProductOptionInventoryStatus.LOW_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns false

        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        with(persistedEntities.single() as DbCatalogProductOptionInventorySignals) {
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        }
    }

    @Test
    fun `handle falls back to global threshold when brand has no override`() {
        registerMockedOption(writeSession, brandLowStockLeadTimeDays = null)
        every {
            computationService.decideInventoryStatus(any(), lowStockLeadTimeDays = 14, forecast = any())
        } returns trailingDecision(ProductOptionInventoryStatus.IN_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns false

        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        with(persistedEntities.single() as DbCatalogProductOptionInventorySignals) {
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
        }
    }

    @Test
    fun `handle records exactly one shadow row when the builder emits`() {
        registerMockedOption(writeSession)
        every { computationService.decideInventoryStatus(any(), any(), any()) } returns
            trailingDecision(ProductOptionInventoryStatus.IN_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns false
        val emitted = InventoryDaysOfSupplyShadowRecord(
            computedAt = Instant.parse("2026-09-08T22:00:00Z"),
            productOptionToken = optionToken.id,
            productToken = productToken.id,
            availableUnits = 10L,
            lowStockLeadTimeDays = 14,
            existingStatus = ProductOptionInventoryStatus.IN_STOCK,
            forecastDaysOfSupply = null,
            forecastStatus = null,
            stockoutWeekStart = null,
            demandSource = ForecastDemandSource.FALLBACK_FLAT,
            forecastAsOfWeek = null,
            forecastModelVersion = null,
        )
        every { shadowComparisonBuilder.build(any()) } returns emitted

        handler.handle(RecomputeOptionInventorySignalsJob(optionToken))

        assertThat(recorded).containsExactly(emitted)
        assertThat(persistedEntities).hasSize(1)
    }

    private fun trailingDecision(status: ProductOptionInventoryStatus): InventoryStatusDecision =
        InventoryStatusDecision(status = status, demandSource = ForecastDemandSource.FALLBACK_FLAT, forecastResult = null)

    /**
     * Builds a mocked product option keyed by [optionToken] and registers it with the mocked
     * [ProductOptionQueries.findByTokenOrNull] lookup against [session]. Takes [session] as the first parameter
     * to satisfy `MustHaveTypedSessionWithDbEntity` (the helper returns a DbEntity-typed value) and actually
     * uses it to bind the lookup, so no `@Suppress` is required.
     */
    private fun registerMockedOption(
        session: WriteSession,
        isDeleted: Boolean = false,
        brandLowStockLeadTimeDays: Int? = null,
        product: DbCatalogProduct? = mockk(relaxed = true) {
            every { token } returns productToken
            every { orderability } returns mockk(relaxed = true) {
                every { minOrderQuantity } returns mockk(relaxed = true) { every { quantity } returns 1 }
                every { unitMultiplier } returns 1
            }
            every { brand } returns mockk<DbCatalogBrand>(relaxed = true) {
                every { lowStockLeadTimeDays } returns brandLowStockLeadTimeDays
            }
        },
    ): DbCatalogProductOption {
        val statesData = mockk<DbCatalogProductOptionStatesData> {
            every { this@mockk.isDeleted } returns isDeleted
            every { backorderedUntilDate } returns null
        }
        val option = mockk<DbCatalogProductOption>(relaxed = true) {
            every { token } returns optionToken
            every { this@mockk.product } returns product
            every { states } returns statesData
        }
        every { ProductOptionQueries.findByTokenOrNull(session, optionToken) } returns option
        return option
    }
}
