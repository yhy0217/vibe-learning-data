package com.faire.catalogs.inventory.signals

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.signals.service.ForecastDaysOfSupplyCalculator.computeDaysOfSupplyFromForecast
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val FIRST_WEEK = LocalDate.parse("2026-07-13")

@TagProductArea(ProductArea.INVENTORY)
internal class ForecastDaysOfSupplyCalculatorTest {

    @Test
    fun `returns fractional days in stockout week`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 15,
            forecast = forecast(10.0, 10.0),
            todayUtc = FIRST_WEEK,
        )

        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(10.5)
            assertThat(stockoutWeekStart).isEqualTo(LocalDate.parse("2026-07-20"))
        }
    }

    @Test
    fun `extrapolates tail at terminal rate`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 100,
            forecast = forecast(10.0, 20.0),
            todayUtc = FIRST_WEEK,
        )

        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(38.5)
            assertThat(stockoutWeekStart).isNull()
        }
    }

    @Test
    fun `prorates current week demand by elapsed days`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 14,
            forecast = forecast(14.0, 14.0),
            todayUtc = LocalDate.parse("2026-07-16"),
        )

        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(7.0)
            assertThat(stockoutWeekStart).isEqualTo(LocalDate.parse("2026-07-20"))
        }
    }

    @Test
    fun `drops fully elapsed weeks before depletion`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 5,
            forecast = forecast(7.0, 7.0, 7.0),
            todayUtc = LocalDate.parse("2026-07-27"),
        )

        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(5.0)
            assertThat(stockoutWeekStart).isEqualTo(LocalDate.parse("2026-07-27"))
        }
    }

    @Test
    fun `handles exact 20 week horizon`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 200,
            forecast = forecast(*DoubleArray(20) { 10.0 }),
            todayUtc = FIRST_WEEK,
        )

        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(140.0)
            assertThat(stockoutWeekStart).isNull()
        }
    }

    @Test
    fun `extrapolates past a 16 week horizon at the terminal rate`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 200,
            forecast = forecast(*DoubleArray(16) { 10.0 }),
            todayUtc = FIRST_WEEK,
        )

        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(140.0)
            assertThat(stockoutWeekStart).isNull()
        }
    }

    @Test
    fun `reports no stockout when the terminal week forecasts no demand`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 14,
            forecast = forecast(7.0, 0.0),
            todayUtc = FIRST_WEEK,
        )

        with(result!!) {
            assertThat(daysOfSupply).isNull()
            assertThat(stockoutWeekStart).isNull()
        }
    }

    @Test
    fun `credits the days before a forecast that starts in the future`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 7,
            forecast = forecast(14.0),
            todayUtc = LocalDate.parse("2026-07-06"),
        )

        // 3.5 days of demand, but the forecast does not start for another 7.
        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(10.5)
            assertThat(stockoutWeekStart).isEqualTo(FIRST_WEEK)
        }
    }

    @Test
    fun `clamps a negative week to no demand without shifting later weeks`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 7,
            forecast = forecast(-5.0, 14.0),
            todayUtc = FIRST_WEEK,
        )

        // Dropping the negative week instead of clamping it would report 3.5.
        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(10.5)
            assertThat(stockoutWeekStart).isEqualTo(LocalDate.parse("2026-07-20"))
        }
    }

    @Test
    fun `returns null when every forecast week has ended`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 30,
            forecast = forecast(10.0, 10.0),
            todayUtc = LocalDate.parse("2026-07-27"),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `reports depleted stock as stocking out in the first open week`() {
        val result = computeDaysOfSupplyFromForecast(
            availableQuantity = 0,
            forecast = forecast(10.0, 10.0),
            todayUtc = LocalDate.parse("2026-07-20"),
        )

        with(result!!) {
            assertThat(daysOfSupply).isEqualTo(0.0)
            assertThat(stockoutWeekStart).isEqualTo(LocalDate.parse("2026-07-20"))
        }
    }

    private fun forecast(vararg weeklyUnits: Double): OptionWeeklyDemandForecast = OptionWeeklyDemandForecast(
        firstWeekStart = FIRST_WEEK,
        weeklyUnits = weeklyUnits.toList(),
        asOfWeek = FIRST_WEEK,
        modelVersion = "test",
    )
}
