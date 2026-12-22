package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE
import com.faire.catalogs.inventory.signals.service.ForecastDaysOfSupplyResult
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService.OptionInventorySignalInputs
import com.faire.catalogs.products.inventory_signals.metrics.ForecastShadowEligibilityMetric
import com.faire.catalogs.products.inventory_signals.metrics.ForecastShadowEligibilityMetric.Decision
import com.faire.catalogs.products.inventory_signals.metrics.ForecastShadowEligibilityMetric.Labels
import com.faire.catalogs.products.inventory_signals.service.ForecastDosShadowSampler
import com.faire.catalogs.products.inventory_signals.service.ForecastShadowComparisonBuilder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer.RecomputedSignal
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.products.inventory.InventoryQuantity
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Instant
import java.time.LocalDate

private val COMPUTED_AT = Instant.parse("2026-09-07T00:00:00Z")
private const val AS_OF_WEEK = "2026-09-07"
private const val STOCKOUT_WEEK_START = "2026-09-14"
private const val AVAILABLE_UNITS = 180L
private const val LOW_STOCK_LEAD_TIME_DAYS = 14
private const val FORECAST_DAYS_OF_SUPPLY = 9.0
private const val FORECAST_MODEL_VERSION = "dos_weekly_v3"
private const val PARTIAL_SAMPLE_RATE = 0.001
private const val MAX_TOKEN_DRAWS = 100_000

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.INVENTORY)
internal class ForecastShadowComparisonBuilderTest {
    private val settings: Settings = mockk()
    private val clock = TestClock(COMPUTED_AT.toDateTime())
    private val builder = ForecastShadowComparisonBuilder(
        settings = settings,
        clock = clock,
    )

    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val productToken = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817) } returns true
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE) } returns 1.0
    }

    @Test
    fun `killswitch off returns null`() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817) } returns false

        assertThat(build()).isNull()
        assertDecisionCount(Decision.KILLSWITCH_OFF, 1)
    }

    @Test
    fun `a backordered option returns null`() {
        val backordered = eligibleInputs().copy(backorderedUntilDate = COMPUTED_AT.toDateTime().plusDays(7))

        assertThat(build(inputs = backordered)).isNull()
        assertDecisionCount(Decision.NOT_ORDERABLE, 1)
    }

    @Test
    fun `an unorderable option returns null`() {
        assertThat(build(inputs = eligibleInputs().copy(isOrderable = false))).isNull()
        assertDecisionCount(Decision.NOT_ORDERABLE, 1)
    }

    @Test
    fun `untracked inventory returns null`() {
        assertThat(build(inputs = eligibleInputs().copy(availableQuantity = InventoryQuantity.Untracked))).isNull()
        assertDecisionCount(Decision.INVENTORY_NOT_TRACKED, 1)
    }

    @Test
    fun `a continue-selling option returns null`() {
        assertThat(build(inputs = eligibleInputs().copy(allowSalesWhenOutOfStock = true))).isNull()
        assertDecisionCount(Decision.CONTINUE_SELLING, 1)
    }

    @Test
    fun `sample rate 0_0 returns null for every option`() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE) } returns 0.0
        val tokens = List(20) { Token.generate<PRODUCT_OPTION>() }

        assertThat(tokens.map { build(productOptionToken = it) }).containsOnlyNulls()
        assertDecisionCount(Decision.NOT_SAMPLED, tokens.size)
    }

    @Test
    fun `sample rate 1_0 yields a record for every eligible option`() {
        val tokens = List(20) { Token.generate<PRODUCT_OPTION>() }

        assertThat(tokens.map { build(productOptionToken = it) }).doesNotContainNull()
        assertDecisionCount(Decision.EMITTED, tokens.size)
    }

    @Test
    fun `an option in the sample stays in the sample across repeated calls`() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE) } returns PARTIAL_SAMPLE_RATE
        val sampledToken = generateUntilSampled()

        val first = build(productOptionToken = sampledToken)!!
        val second = build(productOptionToken = sampledToken)

        assertThat(second).isEqualTo(first)
        assertDecisionCount(Decision.EMITTED, 2)
    }

    @Test
    fun `sampled with a forecast present uses forecast demand and status against the same lead time`() {
        val optionTokenId = productOptionToken.id
        val parentProductTokenId = productToken.id
        val record = build(
            demandSource = ForecastDemandSource.FORECAST,
            forecastResult = ForecastDaysOfSupplyResult(
                daysOfSupply = FORECAST_DAYS_OF_SUPPLY,
                stockoutWeekStart = LocalDate.parse(STOCKOUT_WEEK_START),
            ),
            forecast = forecast(weeklyUnits = listOf(140.0, 140.0)),
        )!!

        with(record) {
            assertThat(computedAt).isEqualTo(COMPUTED_AT)
            assertThat(productOptionToken).isEqualTo(optionTokenId)
            assertThat(productToken).isEqualTo(parentProductTokenId)
            assertThat(availableUnits).isEqualTo(AVAILABLE_UNITS)
            assertThat(lowStockLeadTimeDays).isEqualTo(LOW_STOCK_LEAD_TIME_DAYS)
            assertThat(existingStatus).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
            assertThat(forecastDaysOfSupply).isEqualTo(FORECAST_DAYS_OF_SUPPLY)
            assertThat(forecastStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
            assertThat(stockoutWeekStart).isEqualTo(STOCKOUT_WEEK_START)
            assertThat(demandSource).isEqualTo(ForecastDemandSource.FORECAST)
            assertThat(forecastAsOfWeek).isEqualTo(AS_OF_WEEK)
            assertThat(forecastModelVersion).isEqualTo(FORECAST_MODEL_VERSION)
        }
        assertDecisionCount(Decision.EMITTED, 1)
    }

    @Test
    fun `sampled with no forecast row leaves the forecast columns null`() {
        val record = build()!!

        with(record) {
            assertThat(forecastDaysOfSupply).isNull()
            assertThat(forecastStatus).isNull()
            assertThat(stockoutWeekStart).isNull()
            assertThat(demandSource).isEqualTo(ForecastDemandSource.FALLBACK_FLAT)
            assertThat(forecastAsOfWeek).isNull()
            assertThat(forecastModelVersion).isNull()
            assertThat(existingStatus).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
        }
        assertDecisionCount(Decision.EMITTED, 1)
    }

    @Test
    fun `an option not in the sample returns null`() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE) } returns PARTIAL_SAMPLE_RATE
        val excludedToken = generateUntilExcluded()

        assertThat(build(productOptionToken = excludedToken)).isNull()
        assertDecisionCount(Decision.NOT_SAMPLED, 1)
    }

    private fun assertDecisionCount(decision: Decision, count: Int) {
        assertThatMetric(ForecastShadowEligibilityMetric)
            .withLabels(Labels.DECISION withValue decision)
            .hasCountOf(count)
            .recordedNoOtherMetrics()
    }

    private fun build(
        productOptionToken: Token<PRODUCT_OPTION> = this.productOptionToken,
        inputs: OptionInventorySignalInputs = eligibleInputs(),
        lowStockLeadTimeDays: Int = LOW_STOCK_LEAD_TIME_DAYS,
        existingStatus: ProductOptionInventoryStatus = ProductOptionInventoryStatus.IN_STOCK,
        demandSource: ForecastDemandSource = ForecastDemandSource.FALLBACK_FLAT,
        forecastResult: ForecastDaysOfSupplyResult? = null,
        forecast: OptionWeeklyDemandForecast? = null,
    ): InventoryDaysOfSupplyShadowRecord? {
        return builder.build(
            RecomputedSignal(
                productOptionToken = productOptionToken,
                productToken = productToken,
                inputs = inputs,
                lowStockLeadTimeDays = lowStockLeadTimeDays,
                inventoryStatus = existingStatus,
                isSellingFast = false,
                changed = true,
                demandSource = demandSource,
                forecastResult = forecastResult,
                forecast = forecast,
            ),
        )
    }

    private fun eligibleInputs(): OptionInventorySignalInputs = OptionInventorySignalInputs(
        availableQuantity = InventoryQuantity.Quantity.get(AVAILABLE_UNITS),
        unitsSold7d = 45,
        unitsSold30d = 180,
        unitsSold90d = 0,
        backorderedUntilDate = null,
        isOrderable = true,
        allowSalesWhenOutOfStock = false,
    )

    private fun forecast(weeklyUnits: List<Double>): OptionWeeklyDemandForecast = OptionWeeklyDemandForecast(
        firstWeekStart = LocalDate.parse(AS_OF_WEEK),
        weeklyUnits = weeklyUnits,
        asOfWeek = LocalDate.parse(AS_OF_WEEK),
        modelVersion = FORECAST_MODEL_VERSION,
    )

    private fun generateUntilSampled(): Token<PRODUCT_OPTION> {
        repeat(MAX_TOKEN_DRAWS) {
            val token = Token.generate<PRODUCT_OPTION>()
            if (ForecastDosShadowSampler.isSampled(token.id, PARTIAL_SAMPLE_RATE)) return token
        }
        error("expected to find a sampled token")
    }

    private fun generateUntilExcluded(): Token<PRODUCT_OPTION> {
        repeat(MAX_TOKEN_DRAWS) {
            val token = Token.generate<PRODUCT_OPTION>()
            if (!ForecastDosShadowSampler.isSampled(token.id, PARTIAL_SAMPLE_RATE)) return token
        }
        error("expected to find an excluded token")
    }
}
