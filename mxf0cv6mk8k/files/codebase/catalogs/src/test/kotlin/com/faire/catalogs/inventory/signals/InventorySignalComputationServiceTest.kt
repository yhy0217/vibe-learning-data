package com.faire.catalogs.inventory.signals

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService.OptionInventorySignalInputs
import com.faire.catalogs.inventory.signals.service.InventoryStatusDecision
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.core.time.TestClock
import com.faire.products.inventory.InventoryQuantity
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

private val TODAY_UTC = LocalDate.parse("2026-09-07")
private const val LEAD_TIME_DAYS = 14
private const val FORECAST_MODEL_VERSION = "v1"

@TagProductArea(ProductArea.INVENTORY)
internal class InventorySignalComputationServiceTest {

    private val settings: Settings = mockk()
    private val service = InventorySignalComputationService(
        settings = settings,
        clock = TestClock(TODAY_UTC.atStartOfDay(ZoneOffset.UTC).toInstant().toDateTime()),
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D) } returns 30L
        every { settings.get(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D) } returns 15L
        every { settings.get(INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D) } returns 30L
        every { settings.get(INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO) } returns 1.25
    }

    private fun baseInputs(
        availableQuantity: InventoryQuantity,
        unitsSold30d: Long,
        unitsSold7d: Long = unitsSold30d / 4,
        unitsSold90d: Long = 0L,
        backorderedUntilDate: DateTime? = null,
        isOrderable: Boolean = true,
        allowSalesWhenOutOfStock: Boolean = false,
    ): OptionInventorySignalInputs = OptionInventorySignalInputs(
        availableQuantity = availableQuantity,
        unitsSold7d = unitsSold7d,
        unitsSold30d = unitsSold30d,
        unitsSold90d = unitsSold90d,
        backorderedUntilDate = backorderedUntilDate,
        isOrderable = isOrderable,
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
    )

    private fun forecastFrom(firstWeekStart: LocalDate, vararg weeklyUnits: Double): OptionWeeklyDemandForecast =
        OptionWeeklyDemandForecast(
            firstWeekStart = firstWeekStart,
            weeklyUnits = weeklyUnits.toList(),
            asOfWeek = firstWeekStart,
            modelVersion = FORECAST_MODEL_VERSION,
        )

    private fun decide(
        inputs: OptionInventorySignalInputs,
        forecast: OptionWeeklyDemandForecast?,
    ): InventoryStatusDecision = service.decideInventoryStatus(
        inputs = inputs,
        lowStockLeadTimeDays = LEAD_TIME_DAYS,
        forecast = forecast,
    )

    private fun trailingStatus(
        inputs: OptionInventorySignalInputs,
        lowStockLeadTimeDays: Int,
    ): ProductOptionInventoryStatus = service.decideInventoryStatus(
        inputs = inputs,
        lowStockLeadTimeDays = lowStockLeadTimeDays,
        forecast = null,
    ).status

    private fun assertDecidedWithoutDemand(decision: InventoryStatusDecision, status: ProductOptionInventoryStatus) {
        assertThat(decision).isEqualTo(InventoryStatusDecision(status = status, demandSource = null, forecastResult = null))
    }

    private fun assertDecidedFromTrailingSales(decision: InventoryStatusDecision, status: ProductOptionInventoryStatus) {
        assertThat(decision).isEqualTo(
            InventoryStatusDecision(status = status, demandSource = ForecastDemandSource.FALLBACK_FLAT, forecastResult = null),
        )
    }

    private fun assertDecidedFromForecast(
        decision: InventoryStatusDecision,
        status: ProductOptionInventoryStatus,
        daysOfSupply: Double?,
    ) {
        val forecastResult = decision.forecastResult!!
        with(decision) {
            assertThat(this.status).isEqualTo(status)
            assertThat(demandSource).isEqualTo(ForecastDemandSource.FORECAST)
        }
        assertThat(forecastResult.daysOfSupply).isEqualTo(daysOfSupply)
    }

    @Test
    fun `decideInventoryStatus returns OUT_OF_STOCK for a backordered option before reading the forecast`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(100),
            unitsSold30d = 100,
            backorderedUntilDate = FAIRE_EPOCH,
        )

        assertDecidedWithoutDemand(decide(inputs, forecastFrom(TODAY_UTC, 1.0)), ProductOptionInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `decideInventoryStatus returns IN_STOCK for untracked inventory even when the forecast would flag`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Untracked, unitsSold30d = 300)

        assertDecidedWithoutDemand(decide(inputs, forecastFrom(TODAY_UTC, 700.0)), ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus returns OUT_OF_STOCK for an unorderable option`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(100),
            unitsSold30d = 30,
            isOrderable = false,
        )

        assertDecidedWithoutDemand(decide(inputs, forecastFrom(TODAY_UTC, 1.0)), ProductOptionInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `decideInventoryStatus keeps a continue-selling option at zero units with a forecast IN_STOCK`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(0),
            unitsSold30d = 30,
            allowSalesWhenOutOfStock = true,
        )

        assertDecidedWithoutDemand(decide(inputs, forecastFrom(TODAY_UTC, 70.0)), ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus keeps an oversold continue-selling option with a forecast IN_STOCK`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(-3),
            unitsSold30d = 30,
            allowSalesWhenOutOfStock = true,
        )

        assertDecidedWithoutDemand(decide(inputs, forecastFrom(TODAY_UTC, 70.0)), ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus lets the forecast flag LOW_STOCK on a continue-selling option with stock left`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity(15),
            unitsSold30d = 30,
            allowSalesWhenOutOfStock = true,
        )

        assertDecidedFromForecast(
            decision = decide(inputs, forecastFrom(TODAY_UTC, 70.0)),
            status = ProductOptionInventoryStatus.LOW_STOCK,
            daysOfSupply = 1.5,
        )
    }

    @Test
    fun `decideInventoryStatus returns OUT_OF_STOCK for a backordered continue-selling option`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(0),
            unitsSold30d = 30,
            backorderedUntilDate = FAIRE_EPOCH,
            allowSalesWhenOutOfStock = true,
        )

        assertDecidedWithoutDemand(decide(inputs, forecastFrom(TODAY_UTC, 70.0)), ProductOptionInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `decideInventoryStatus flags LOW_STOCK from the forecast where the trailing rule does not`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Quantity(15), unitsSold30d = 30)

        assertDecidedFromForecast(
            decision = decide(inputs, forecastFrom(TODAY_UTC, 70.0)),
            status = ProductOptionInventoryStatus.LOW_STOCK,
            daysOfSupply = 1.5,
        )
        assertThat(trailingStatus(inputs, LEAD_TIME_DAYS)).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus keeps IN_STOCK from the forecast where the trailing rule would flag`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Quantity(5), unitsSold30d = 30)

        assertDecidedFromForecast(
            decision = decide(inputs, forecastFrom(TODAY_UTC, 1.75)),
            status = ProductOptionInventoryStatus.IN_STOCK,
            daysOfSupply = 20.0,
        )
        assertThat(trailingStatus(inputs, LEAD_TIME_DAYS)).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus keeps a forecast-backed option under the sales floor IN_STOCK`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity(15),
            unitsSold30d = 29,
            unitsSold90d = 14,
        )

        assertDecidedFromForecast(
            decision = decide(inputs, forecastFrom(TODAY_UTC, 70.0)),
            status = ProductOptionInventoryStatus.IN_STOCK,
            daysOfSupply = 1.5,
        )
    }

    @Test
    fun `decideInventoryStatus keeps IN_STOCK when the forecast predicts no stockout`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Quantity(5), unitsSold30d = 30)

        assertDecidedFromForecast(
            decision = decide(inputs, forecastFrom(TODAY_UTC, 0.0)),
            status = ProductOptionInventoryStatus.IN_STOCK,
            daysOfSupply = null,
        )
    }

    @Test
    fun `decideInventoryStatus takes the trailing rule for an option without a forecast`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Quantity(5), unitsSold30d = 30)

        assertDecidedFromTrailingSales(decide(inputs, forecast = null), ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus takes the trailing rule when every forecast week has ended`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Quantity(5), unitsSold30d = 30)

        assertDecidedFromTrailingSales(
            decision = decide(inputs, forecastFrom(TODAY_UTC.minusWeeks(2), 1.0, 1.0)),
            status = ProductOptionInventoryStatus.LOW_STOCK,
        )
    }

    @Test
    fun `meetsLowStockSalesFloor holds when only the L90D floor is met`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Quantity(5), unitsSold30d = 29, unitsSold90d = 15)

        assertThat(service.meetsLowStockSalesFloor(inputs)).isTrue()
    }

    @Test
    fun `meetsLowStockSalesFloor fails when neither floor is met`() {
        val inputs = baseInputs(availableQuantity = InventoryQuantity.Quantity(5), unitsSold30d = 29, unitsSold90d = 14)

        assertThat(service.meetsLowStockSalesFloor(inputs)).isFalse()
    }

    @Test
    fun `computeSellingFast returns true when L7D velocity exceeds 1_25x prior-23d baseline`() {
        // L7=42 → L7 daily = 6.0; P23 = (60-42)/23 ≈ 0.78; 6.0 > 1.25 × 0.78 = 0.98
        assertThat(service.computeSellingFast(unitsSold7d = 42, unitsSold30d = 60)).isTrue()
    }

    @Test
    fun `computeSellingFast returns false when ratio not exceeded`() {
        // L7=14 → L7 daily = 2.0; P23 = (60-14)/23 = 2.0; 2.0 NOT > 1.25 × 2.0 = 2.5
        assertThat(service.computeSellingFast(unitsSold7d = 14, unitsSold30d = 60)).isFalse()
    }

    @Test
    fun `computeSellingFast returns false when unitsSold30d below min-velocity floor`() {
        // Floor is 30; 29 should return false even with high recent activity
        assertThat(service.computeSellingFast(unitsSold7d = 29, unitsSold30d = 29)).isFalse()
    }

    @Test
    fun `computeSellingFast returns false when both velocities are zero`() {
        assertThat(service.computeSellingFast(unitsSold7d = 0, unitsSold30d = 0)).isFalse()
    }

    @Test
    fun `computeSellingFast returns true when all sales concentrated in last 7 days (P23 baseline is zero)`() {
        // unitsSold30d == unitsSold7d → P23 daily = 0; any positive L7 daily exceeds 1.25 × 0 = 0
        assertThat(service.computeSellingFast(unitsSold7d = 30, unitsSold30d = 30)).isTrue()
    }

    @Test
    fun `decideInventoryStatus without a forecast returns LOW_STOCK when days of supply under 14 and 30d velocity guard passes`() {
        // unitsSold30d = 30 → daily = 1; available = 13 → 13 days of supply < 14
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(13),
            unitsSold30d = 30,
            unitsSold7d = 7,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast returns OUT_OF_STOCK when backorderedUntilDate set`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(100),
            unitsSold30d = 100,
            backorderedUntilDate = FAIRE_EPOCH,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast skips low stock for untracked inventory and returns IN_STOCK`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Untracked,
            unitsSold30d = 300,
            unitsSold7d = 70,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast returns IN_STOCK when units_sold_30d below velocity guard`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(5),
            unitsSold30d = 29,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast returns OUT_OF_STOCK when the option is not orderable`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(3),
            isOrderable = false,
            unitsSold30d = 60,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast returns IN_STOCK for an orderable option with a single available unit`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(1),
            unitsSold30d = 0,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast returns IN_STOCK when inventory is untracked even if not orderable`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Untracked,
            isOrderable = false,
            unitsSold30d = 60,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast returns IN_STOCK when days of supply at or above 14`() {
        // unitsSold30d = 30 → daily = 1; available = 14 → 14 days of supply (boundary, NOT low)
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(14),
            unitsSold30d = 30,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast flags LOW_STOCK when threshold is stricter than days of supply`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(6),
            unitsSold30d = 30,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 7))
            .isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast flags LOW_STOCK when threshold extends beyond days of supply`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(20),
            unitsSold30d = 30,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 30))
            .isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast respects slow-mover gate even when threshold would flag LOW_STOCK`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(1),
            unitsSold30d = 29,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 90))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast hybrid both L30D and L90D pass — proceeds to days-of-supply`() {
        // L30D=30 (>=30) AND L90D=15 (>=15) → qualifies. dailyVelocity = max(1.0, 15/90=0.167) = 1.0.
        // available=5 → daysOfSupply=5 < 14 → LOW_STOCK.
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(5),
            unitsSold30d = 30,
            unitsSold90d = 15,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast hybrid L30D passes L90D fails — proceeds to days-of-supply`() {
        // L30D=30 qualifies; L90D=14 (<15) does not. Either qualifying gate is enough.
        // dailyVelocity = max(30/30=1.0, 14/90=0.156) = 1.0; available=5 → daysOfSupply=5 < 14 → LOW_STOCK.
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(5),
            unitsSold30d = 30,
            unitsSold90d = 14,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast hybrid L30D fails L90D passes — proceeds to days-of-supply`() {
        // L30D=29 (<30) does not qualify; L90D=15 (>=15) does. Slow-mover gate satisfied by L90D alone.
        // dailyVelocity = max(29/30=0.967, 15/90=0.167) = 0.967; available=5 → daysOfSupply≈5.17 < 14 → LOW_STOCK.
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(5),
            unitsSold30d = 29,
            unitsSold90d = 15,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast hybrid both L30D and L90D fail — IN_STOCK`() {
        // L30D=29 (<30) AND L90D=14 (<15). Neither qualifies → early-return IN_STOCK before days-of-supply.
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(1),
            unitsSold30d = 29,
            unitsSold90d = 14,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast uses L90D velocity when it dominates — LOW_STOCK case`() {
        // L30D=0 (no recent activity) → L30D/30 = 0; L90D=15 → L90D/90 = 0.167.
        // Qualified via L90D (15>=15). dailyVelocity = max(0, 0.167) = 0.167.
        // available=1 → daysOfSupply ≈ 6.0 < 14 → LOW_STOCK.
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(1),
            unitsSold30d = 0,
            unitsSold7d = 0,
            unitsSold90d = 15,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `decideInventoryStatus without a forecast uses L90D velocity when it dominates — IN_STOCK case`() {
        // Same L90D-only qualification, but enough available stock that 90d-velocity still leaves >=14 days.
        // dailyVelocity = 0.167; daysOfSupply = 5 / 0.167 ≈ 30 → IN_STOCK.
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(5),
            unitsSold30d = 0,
            unitsSold7d = 0,
            unitsSold90d = 15,
        )
        assertThat(trailingStatus(inputs, lowStockLeadTimeDays = 14))
            .isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
    }

    @Test
    fun `recomputeInventoryStatusForProduct returns IN_STOCK when at least one option is IN_STOCK with OUT_OF_STOCK`() {
        // PRD: "If at least one option is in stock, the product is in stock"
        val productStatus = service.recomputeInventoryStatusForProduct(
            listOf(ProductOptionInventoryStatus.OUT_OF_STOCK, ProductOptionInventoryStatus.IN_STOCK),
        )
        assertThat(productStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `recomputeInventoryStatusForProduct returns IN_STOCK when at least one option is IN_STOCK with LOW_STOCK`() {
        // PRD: "If at least one option is in stock, the product is in stock" — IN_STOCK dominates LOW_STOCK
        val productStatus = service.recomputeInventoryStatusForProduct(
            listOf(ProductOptionInventoryStatus.IN_STOCK, ProductOptionInventoryStatus.LOW_STOCK),
        )
        assertThat(productStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `recomputeInventoryStatusForProduct returns LOW_STOCK when mix of LOW_STOCK and OUT_OF_STOCK`() {
        val productStatus = service.recomputeInventoryStatusForProduct(
            listOf(ProductOptionInventoryStatus.LOW_STOCK, ProductOptionInventoryStatus.OUT_OF_STOCK),
        )
        assertThat(productStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `recomputeInventoryStatusForProduct returns LOW_STOCK when all options LOW_STOCK`() {
        val productStatus = service.recomputeInventoryStatusForProduct(
            listOf(ProductOptionInventoryStatus.LOW_STOCK, ProductOptionInventoryStatus.LOW_STOCK),
        )
        assertThat(productStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `recomputeInventoryStatusForProduct returns OUT_OF_STOCK when all options OUT_OF_STOCK`() {
        val productStatus = service.recomputeInventoryStatusForProduct(
            listOf(ProductOptionInventoryStatus.OUT_OF_STOCK, ProductOptionInventoryStatus.OUT_OF_STOCK),
        )
        assertThat(productStatus).isEqualTo(ProductInventoryStatus.OUT_OF_STOCK)
    }

    @Test
    fun `recomputeInventoryStatusForProduct returns IN_STOCK when only IN_STOCK options`() {
        val productStatus = service.recomputeInventoryStatusForProduct(
            listOf(ProductOptionInventoryStatus.IN_STOCK, ProductOptionInventoryStatus.IN_STOCK),
        )
        assertThat(productStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `recomputeInventoryStatusForProduct returns UNKNOWN for empty input`() {
        assertThat(service.recomputeInventoryStatusForProduct(listOf()))
            .isEqualTo(ProductInventoryStatus.UNKNOWN)
    }

    @Test
    fun `recomputeSellingFastForProduct is true if any option selling fast`() {
        assertThat(service.recomputeSellingFastForProduct(listOf(false, true, false))).isTrue()
    }

    @Test
    fun `recomputeSellingFastForProduct is false when no options are selling fast`() {
        assertThat(service.recomputeSellingFastForProduct(listOf(false, false))).isFalse()
    }

    @Test
    fun `recomputeSellingFastForProduct is false for empty input`() {
        assertThat(service.recomputeSellingFastForProduct(listOf())).isFalse()
    }

    @Test
    fun `computeDailyVelocityBasedOnPastSales returns null when neither L30D nor L90D floor is met`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(10),
            unitsSold30d = 29,
            unitsSold90d = 14,
        )
        assertThat(service.computeDailyVelocityBasedOnPastSales(inputs)).isNull()
    }

    @Test
    fun `computeDailyVelocityBasedOnPastSales returns max of L30D and L90D daily rates when a floor is met`() {
        val inputs = baseInputs(
            availableQuantity = InventoryQuantity.Quantity.get(10),
            unitsSold30d = 30,
            unitsSold90d = 15,
        )
        assertThat(service.computeDailyVelocityBasedOnPastSales(inputs)).isEqualTo(1.0)
    }
}
