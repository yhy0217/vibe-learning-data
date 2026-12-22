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
import com.faire.catalogs.products.inventory_signals.service.ForecastShadowComparisonBuilder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.OptionForecastLoader
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsPageJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
import java.time.Instant
import java.time.LocalDate

private const val READ_EVENT = "forecast read"
private const val TRANSACTION_EVENT = "transaction"
private val FORECAST_WEEK_START = LocalDate.parse("2026-09-07")
private const val FORECAST_WEEKLY_UNITS = 10.0
private const val FORECAST_MODEL_VERSION = "v1"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class RecomputeBrandInventorySignalsPageJobHandlerTest {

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
    private val forecastReads: MutableList<Collection<Token<PRODUCT_OPTION>>> = mutableListOf()

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val liveOptionToken = Token.generate<PRODUCT_OPTION>()
    private val deletedOptionToken = Token.generate<PRODUCT_OPTION>()
    private val missingOptionToken = Token.generate<PRODUCT_OPTION>()
    private val siblingOptionToken = Token.generate<PRODUCT_OPTION>()
    private val siblingForecast = OptionWeeklyDemandForecast(
        firstWeekStart = FORECAST_WEEK_START,
        weeklyUnits = listOf(FORECAST_WEEKLY_UNITS),
        asOfWeek = FORECAST_WEEK_START,
        modelVersion = FORECAST_MODEL_VERSION,
    )

    private val persistedEntities: MutableList<DbEntity> = mutableListOf()

    private lateinit var handler: RecomputeBrandInventorySignalsPageJobHandler

    @BeforeEach
    fun setUp() {
        mockkObject(ProductOptionQueries)
        mockkObject(ProductOptionUnitsSoldQueries)
        mockkObject(ProductOptionInventorySignalsQueries)

        every { settings.get(INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD) } returns 14.0
        every { computationService.decideInventoryStatus(any(), any(), any()) } returns
            trailingDecision(ProductOptionInventoryStatus.IN_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns false
        every { combinedInventoryQuantityReader.getCombinedQuantitiesInSession(any(), any()) } returns mapOf()
        every { ProductOptionUnitsSoldQueries.findByTokens(any(), any()) } returns listOf()

        every { transactor.callPrimary<Any?>(any(), any()) } answers {
            events += TRANSACTION_EVENT
            secondArg<(WriteSession) -> Any?>().invoke(writeSession)
        }
        stubForecasts { null }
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

        every { productBrandAvailabilityManager.computeOptionAvailabilities(any(), any()) } returns
            mapOf(liveOptionToken to IN_STOCK, deletedOptionToken to IN_STOCK, missingOptionToken to IN_STOCK)
        every { shadowComparisonBuilder.build(any()) } returns null
        every { shadowRecorder.addRecord(any()) } answers {
            recorded += firstArg<InventoryDaysOfSupplyShadowRecord>()
            null
        }
        handler = RecomputeBrandInventorySignalsPageJobHandler(
            transactor = transactor,
            jobPublisher = jobPublisher,
            computationService = computationService,
            settings = settings,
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
    }

    @Test
    fun `handle recomputes only non-deleted options and publishes one Maybe job for the page`() {
        val pageTokens = listOf(liveOptionToken, deletedOptionToken, missingOptionToken)
        val liveOption = registerMockedOption(writeSession, liveOptionToken, isDeleted = false)
        val deletedOption = registerMockedOption(writeSession, deletedOptionToken, isDeleted = true)
        every { ProductOptionQueries.findByTokens(writeSession, pageTokens) } returns listOf(
            liveOption,
            deletedOption,
        )

        val result = handler.handle(
            RecomputeBrandInventorySignalsPageJob(brandToken = brandToken, productOptionTokens = pageTokens),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(persistedEntities).hasSize(1)
        assertThat((persistedEntities.single() as DbCatalogProductOptionInventorySignals).token).isEqualTo(liveOptionToken)
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .containsExactly(MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(productToken)))
    }

    @Test
    fun `handle reads the page's forecasts once before the transaction and hands each option its own forecast`() {
        val pageTokens = listOf(liveOptionToken, siblingOptionToken)
        val liveOption = registerMockedOption(writeSession, liveOptionToken)
        val siblingOption = registerMockedOption(writeSession, siblingOptionToken)
        every { ProductOptionQueries.findByTokens(writeSession, pageTokens) } returns listOf(liveOption, siblingOption)
        stubForecasts { token -> siblingForecast.takeIf { token == siblingOptionToken } }
        val decidedForecasts = mutableListOf<OptionWeeklyDemandForecast?>()
        every { computationService.decideInventoryStatus(any(), any(), any()) } answers {
            decidedForecasts += arg<OptionWeeklyDemandForecast?>(2)
            trailingDecision(ProductOptionInventoryStatus.IN_STOCK)
        }

        handler.handle(RecomputeBrandInventorySignalsPageJob(brandToken = brandToken, productOptionTokens = pageTokens))

        assertThat(events).containsExactly(READ_EVENT, TRANSACTION_EVENT)
        assertThat(forecastReads).containsExactly(pageTokens)
        assertThat(decidedForecasts).containsExactly(null, siblingForecast)
    }

    @Test
    fun `handle marks an option out of stock when it is not currently orderable`() {
        val liveOption = registerMockedOption(writeSession, liveOptionToken, isDeleted = false)
        every { ProductOptionQueries.findByTokens(writeSession, listOf(liveOptionToken)) } returns listOf(liveOption)
        every { productBrandAvailabilityManager.computeOptionAvailabilities(any(), any()) } returns
            mapOf(liveOptionToken to OUT_OF_STOCK)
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

        handler.handle(
            RecomputeBrandInventorySignalsPageJob(brandToken = brandToken, productOptionTokens = listOf(liveOptionToken)),
        )

        with(persistedEntities.single() as DbCatalogProductOptionInventorySignals) {
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.OUT_OF_STOCK)
        }
    }

    @Test
    fun `handle is a no-op when the page payload resolves to zero existing options`() {
        every { ProductOptionQueries.findByTokens(writeSession, listOf(missingOptionToken)) } returns listOf()

        handler.handle(
            RecomputeBrandInventorySignalsPageJob(brandToken = brandToken, productOptionTokens = listOf(missingOptionToken)),
        )

        assertThat(persistedEntities).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>()).isEmpty()
    }

    @Test
    fun `handle records exactly one shadow row for the live option when the builder emits`() {
        val liveOption = registerMockedOption(writeSession, liveOptionToken, isDeleted = false)
        every { ProductOptionQueries.findByTokens(writeSession, listOf(liveOptionToken)) } returns listOf(liveOption)
        val emitted = InventoryDaysOfSupplyShadowRecord(
            computedAt = Instant.parse("2026-09-08T22:00:00Z"),
            productOptionToken = liveOptionToken.id,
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

        handler.handle(
            RecomputeBrandInventorySignalsPageJob(brandToken = brandToken, productOptionTokens = listOf(liveOptionToken)),
        )

        assertThat(recorded).containsExactly(emitted)
        assertThat(persistedEntities).hasSize(1)
    }

    private fun stubForecasts(forecastFor: (Token<PRODUCT_OPTION>) -> OptionWeeklyDemandForecast?) {
        every { forecastLoader.load(any()) } answers {
            val tokens = firstArg<Collection<Token<PRODUCT_OPTION>>>()
            events += READ_EVENT
            forecastReads += tokens
            tokens.associateWith(forecastFor)
        }
    }

    private fun trailingDecision(status: ProductOptionInventoryStatus): InventoryStatusDecision =
        InventoryStatusDecision(status = status, demandSource = ForecastDemandSource.FALLBACK_FLAT, forecastResult = null)

    private fun registerMockedOption(
        session: WriteSession,
        optionToken: Token<PRODUCT_OPTION>,
        isDeleted: Boolean = false,
        brandLowStockLeadTimeDays: Int? = null,
        productTokenOverride: Token<PRODUCT> = productToken,
        dbProduct: DbCatalogProduct? = mockk(relaxed = true) {
            every { token } returns productTokenOverride
            every { orderability } returns mockk(relaxed = true) {
                every { minOrderQuantity } returns mockk(relaxed = true) { every { quantity } returns 1 }
                every { unitMultiplier } returns 1
            }
            every { brand } returns mockk<DbCatalogBrand>(relaxed = true) {
                every { lowStockLeadTimeDays } returns brandLowStockLeadTimeDays
            }
        },
    ): DbCatalogProductOption {
        every { ProductOptionInventorySignalsQueries.findByTokenOrNull(session, optionToken) } returns null

        val statesData = mockk<DbCatalogProductOptionStatesData> {
            every { this@mockk.isDeleted } returns isDeleted
            every { backorderedUntilDate } returns null
        }
        return mockk(relaxed = true) {
            every { token } returns optionToken
            every { this@mockk.product } returns dbProduct
            every { states } returns statesData
        }
    }
}
