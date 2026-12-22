package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD
import com.faire.catalogs.inventory.signals.service.ForecastDaysOfSupplyResult
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.inventory.signals.service.InventoryStatusDecision
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductBrandAvailabilityData
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionStatesData
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.inventory_signals.metrics.LowStockDemandSourceMetric
import com.faire.catalogs.products.inventory_signals.service.ForecastShadowComparisonBuilder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.DbEntity
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Instant
import java.time.LocalDate

private const val PERSIST_EVENT = "persist"
private const val BUILD_EVENT = "builder"
private const val RECORD_EVENT = "recorder"
private const val BUILD_FAILURE_MESSAGE = "forecast read failed"
private const val GLOBAL_LEAD_TIME_DAYS = 14
private const val BRAND_LEAD_TIME_DAYS = 7
private const val UNITS_SOLD = 30L
private const val AVAILABLE_UNITS = 10L
private val COMPUTED_AT = Instant.parse("2026-09-08T22:00:00Z")
private const val FORECAST_DAYS_OF_SUPPLY = 4.0
private const val FORECAST_MODEL_VERSION = "dos_weekly_v3"

@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class OptionInventorySignalRecomputerTest {

    private val writeSession: WriteSession = mockk(relaxed = true)
    private val computationService: InventorySignalComputationService = mockk(relaxed = true)
    private val settings: Settings = mockk()
    private val shadowComparisonBuilder: ForecastShadowComparisonBuilder = mockk()
    private val shadowRecorder: InventoryDaysOfSupplyShadowKinesisRecorder = mockk(relaxed = true)
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader = mockk()
    private val recomputer = OptionInventorySignalRecomputer(combinedInventoryQuantityReader)
    private val forecast = OptionWeeklyDemandForecast(
        firstWeekStart = LocalDate.parse("2026-09-07"),
        weeklyUnits = listOf(17.5),
        asOfWeek = LocalDate.parse("2026-09-07"),
        modelVersion = FORECAST_MODEL_VERSION,
    )
    private val forecastResult = ForecastDaysOfSupplyResult(
        daysOfSupply = FORECAST_DAYS_OF_SUPPLY,
        stockoutWeekStart = LocalDate.parse("2026-09-07"),
    )

    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val productToken = Token.generate<PRODUCT>()
    private val persistedEntities: MutableList<DbEntity> = mutableListOf()
    private val events: MutableList<String> = mutableListOf()
    private val buildCalls: MutableList<OptionInventorySignalRecomputer.RecomputedSignal> = mutableListOf()
    private val recorded: MutableList<InventoryDaysOfSupplyShadowRecord> = mutableListOf()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductOptionUnitsSoldQueries)
        mockkObject(ProductOptionInventorySignalsQueries)

        every { ProductOptionUnitsSoldQueries.findByTokens(writeSession, setOf(optionToken)) } returns listOf()
        every { combinedInventoryQuantityReader.getCombinedQuantitiesInSession(writeSession, setOf(optionToken)) } returns mapOf()
        every { ProductOptionInventorySignalsQueries.findByTokenOrNull(writeSession, optionToken) } returns null
        every { settings.get(INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD) } returns GLOBAL_LEAD_TIME_DAYS.toDouble()
        every { computationService.decideInventoryStatus(any(), any(), any()) } returns
            trailingDecision(ProductOptionInventoryStatus.IN_STOCK)
        every { computationService.computeSellingFast(any(), any()) } returns false

        every { writeSession.save(any<DbEntity>()) } answers {
            events += PERSIST_EVENT
            val entity = firstArg<DbEntity>()
            persistedEntities += entity
            entity
        }
        every { writeSession.update(any<DbEntity>()) } answers {
            events += PERSIST_EVENT
            val entity = firstArg<DbEntity>()
            persistedEntities += entity
            entity
        }
        every { shadowComparisonBuilder.build(any()) } answers {
            events += BUILD_EVENT
            buildCalls += firstArg<OptionInventorySignalRecomputer.RecomputedSignal>()
            shadowRecord()
        }
        every { shadowRecorder.addRecord(any()) } answers {
            events += RECORD_EVENT
            recorded += firstArg<InventoryDaysOfSupplyShadowRecord>()
            null
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(
            ProductOptionUnitsSoldQueries,
            ProductOptionInventorySignalsQueries,
        )
    }

    @Test
    fun `persists live status before invoking the shadow builder and hands the same values through`() {
        val dbOption = registerMockedOption(writeSession, brandLowStockLeadTimeDays = BRAND_LEAD_TIME_DAYS)
        every {
            computationService.decideInventoryStatus(any(), lowStockLeadTimeDays = BRAND_LEAD_TIME_DAYS, forecast = any())
        } returns trailingDecision(ProductOptionInventoryStatus.LOW_STOCK)

        recomputeThenMaybeRecord(writeSession, dbOption)

        assertThat(events).containsExactly(PERSIST_EVENT, BUILD_EVENT, RECORD_EVENT)
        assertThat(recorded).containsExactly(shadowRecord())
        assertThat(persistedStatus()).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        with(buildCalls.single()) {
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(productToken).isEqualTo(this@OptionInventorySignalRecomputerTest.productToken)
            assertThat(lowStockLeadTimeDays).isEqualTo(BRAND_LEAD_TIME_DAYS)
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
            assertThat(inputs.isOrderable).isTrue()
        }
    }

    @Test
    fun `builder returning null is not handed to the recorder`() {
        val dbOption = registerMockedOption(writeSession)
        every { shadowComparisonBuilder.build(any()) } answers {
            events += BUILD_EVENT
            null
        }

        recomputeThenMaybeRecord(writeSession, dbOption)

        assertThat(events).containsExactly(PERSIST_EVENT, BUILD_EVENT)
        assertThat(recorded).isEmpty()
        assertThat(persistedEntities).hasSize(1)
    }

    @Test
    fun `builder throw still persists the live status`() {
        val dbOption = registerMockedOption(writeSession)
        every { shadowComparisonBuilder.build(any()) } answers {
            events += BUILD_EVENT
            error(BUILD_FAILURE_MESSAGE)
        }

        assertThatCode {
            recomputeThenMaybeRecord(writeSession, dbOption)
        }.doesNotThrowAnyException()

        assertThat(events).containsExactly(PERSIST_EVENT, BUILD_EVENT)
        assertThat(recorded).isEmpty()
        assertThat(persistedStatus()).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `hands the global lead time the live path persisted when the brand has no override`() {
        val dbOption = registerMockedOption(writeSession, brandLowStockLeadTimeDays = null)
        every { ProductOptionUnitsSoldQueries.findByTokens(writeSession, setOf(optionToken)) } returns listOf(
            mockk<DbCatalogProductOptionUnitsSold> {
                every { token } returns optionToken
                every { unitsSold7d } returns UNITS_SOLD
                every { unitsSold30d } returns UNITS_SOLD
                every { unitsSold90d } returns UNITS_SOLD
            },
        )
        every { combinedInventoryQuantityReader.getCombinedQuantitiesInSession(writeSession, setOf(optionToken)) } returns
            mapOf(
                optionToken to OptionInventoryQuantities(
                    onHand = InventoryQuantity.Quantity(AVAILABLE_UNITS),
                    committed = InventoryQuantity.Quantity.Zero,
                ),
            )

        recomputeThenMaybeRecord(writeSession, dbOption)

        with(buildCalls.single()) {
            assertThat(lowStockLeadTimeDays).isEqualTo(GLOBAL_LEAD_TIME_DAYS)
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
            assertThat(inputs.unitsSold30d).isEqualTo(UNITS_SOLD)
            assertThat(inputs.availableQuantity).isEqualTo(InventoryQuantity.Quantity(AVAILABLE_UNITS))
        }
        assertThat(persistedStatus()).isEqualTo(buildCalls.single().inventoryStatus)
    }

    @Test
    fun `carries the product's continue-selling setting into the inputs`() {
        val dbOption = registerMockedOption(writeSession, allowSalesWhenOutOfStock = true)

        recomputeThenMaybeRecord(writeSession, dbOption)

        assertThat(buildCalls.single().inputs.allowSalesWhenOutOfStock).isTrue()
    }

    @Test
    fun `persists the decision's status and carries its demand source and forecast result`() {
        val dbOption = registerMockedOption(writeSession)
        every { computationService.decideInventoryStatus(any(), any(), forecast) } returns InventoryStatusDecision(
            status = ProductOptionInventoryStatus.LOW_STOCK,
            demandSource = ForecastDemandSource.FORECAST,
            forecastResult = forecastResult,
        )

        val recomputed = recompute(writeSession, dbOption, forecast)

        assertThat(persistedStatus()).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        with(recomputed) {
            assertThat(inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
            assertThat(demandSource).isEqualTo(ForecastDemandSource.FORECAST)
            assertThat(forecastResult).isEqualTo(this@OptionInventorySignalRecomputerTest.forecastResult)
            assertThat(forecast).isEqualTo(this@OptionInventorySignalRecomputerTest.forecast)
        }
    }

    @Test
    fun `carries no forecast when the decision did not come from one`() {
        val dbOption = registerMockedOption(writeSession)

        val recomputed = recompute(writeSession, dbOption, forecast)

        with(recomputed) {
            assertThat(demandSource).isEqualTo(ForecastDemandSource.FALLBACK_FLAT)
            assertThat(forecastResult).isNull()
            assertThat(forecast).isNull()
        }
    }

    @Test
    fun `recordAfterCommit counts the decision's demand source once`() {
        val dbOption = registerMockedOption(writeSession)

        recomputeThenMaybeRecord(writeSession, dbOption)

        assertThatMetric(LowStockDemandSourceMetric)
            .withLabels(LowStockDemandSourceMetric.Labels.SOURCE withValue ForecastDemandSource.FALLBACK_FLAT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `recordAfterCommit counts nothing when the status was settled before supply mattered`() {
        val dbOption = registerMockedOption(writeSession)
        every { computationService.decideInventoryStatus(any(), any(), any()) } returns InventoryStatusDecision(
            status = ProductOptionInventoryStatus.OUT_OF_STOCK,
            demandSource = null,
            forecastResult = null,
        )

        recomputeThenMaybeRecord(writeSession, dbOption)

        assertThatMetric(LowStockDemandSourceMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `building inputs for an option outside the read sources fails instead of reading no sales`() {
        val dbOption = registerMockedOption(writeSession)
        val sourcesForAnotherOption = OptionInventorySignalRecomputer.OptionSignalSources(
            productOptionTokens = setOf(Token.generate()),
            unitsSoldByToken = mapOf(),
            availableQuantitiesByToken = mapOf(),
        )

        assertThatThrownBy {
            recomputer.buildInputs(
                session = writeSession,
                dbProductOption = dbOption,
                dbProduct = dbOption.product!!,
                isOrderable = true,
                sources = sourcesForAnotherOption,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun recompute(
        session: WriteSession,
        dbOption: DbCatalogProductOption,
        forecast: OptionWeeklyDemandForecast? = null,
    ): OptionInventorySignalRecomputer.RecomputedSignal = recomputer.recomputeAndUpsert(
        session = session,
        dbProductOption = dbOption,
        dbProduct = dbOption.product!!,
        computationService = computationService,
        settings = settings,
        isOrderable = true,
        forecast = forecast,
        sources = recomputer.readSignalSources(session, setOf(dbOption.token)),
    )

    private fun trailingDecision(status: ProductOptionInventoryStatus): InventoryStatusDecision =
        InventoryStatusDecision(status = status, demandSource = ForecastDemandSource.FALLBACK_FLAT, forecastResult = null)

    private fun recomputeThenMaybeRecord(
        session: WriteSession,
        dbOption: DbCatalogProductOption,
    ) {
        val recomputed = recompute(session, dbOption)
        recomputer.recordAfterCommit(
            recomputed = recomputed,
            shadowComparisonBuilder = shadowComparisonBuilder,
            shadowRecorder = shadowRecorder,
        )
    }

    private fun registerMockedOption(
        session: WriteSession,
        brandLowStockLeadTimeDays: Int? = null,
        allowSalesWhenOutOfStock: Boolean = false,
    ): DbCatalogProductOption {
        every { ProductOptionUnitsSoldQueries.findByTokens(session, setOf(optionToken)) } returns listOf()
        val product = mockk<DbCatalogProduct>(relaxed = true) {
            every { token } returns productToken
            every { brand } returns mockk<DbCatalogBrand>(relaxed = true) {
                every { lowStockLeadTimeDays } returns brandLowStockLeadTimeDays
            }
            every { brandAvailability } returns mockk<DbCatalogProductBrandAvailabilityData> {
                every { this@mockk.allowSalesWhenOutOfStock } returns allowSalesWhenOutOfStock
            }
        }
        val statesData = mockk<DbCatalogProductOptionStatesData> {
            every { this@mockk.isDeleted } returns false
            every { backorderedUntilDate } returns null
        }
        return mockk(relaxed = true) {
            every { token } returns optionToken
            every { this@mockk.product } returns product
            every { states } returns statesData
        }
    }

    private fun persistedStatus(): ProductOptionInventoryStatus =
        (persistedEntities.single() as DbCatalogProductOptionInventorySignals).inventoryStatus

    private fun shadowRecord(): InventoryDaysOfSupplyShadowRecord = InventoryDaysOfSupplyShadowRecord(
        computedAt = COMPUTED_AT,
        productOptionToken = optionToken.id,
        productToken = productToken.id,
        availableUnits = AVAILABLE_UNITS,
        lowStockLeadTimeDays = GLOBAL_LEAD_TIME_DAYS,
        existingStatus = ProductOptionInventoryStatus.IN_STOCK,
        forecastDaysOfSupply = null,
        forecastStatus = null,
        stockoutWeekStart = null,
        demandSource = ForecastDemandSource.FALLBACK_FLAT,
        forecastAsOfWeek = null,
        forecastModelVersion = null,
    )
}
