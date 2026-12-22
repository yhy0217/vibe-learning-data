package com.faire.catalogs.inventory.signals.service

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val DAYS_PER_WEEK = 7.0

/**
 * Predicts how many days of stock an option has left by walking Data Science's weekly unit forecast.
 *
 * The existing signal divides available stock by a trailing 30d/90d sales rate, which carries no
 * seasonality and cannot see a trend break. This walks the forecast instead, so a peak four weeks
 * out pulls the predicted stockout earlier than a flat rate ever would.
 *
 * Weeks come from [OptionWeeklyDemandForecast], whose dates are implicit by index, so the series is
 * ordered, gap-free, and non-null by construction. The walk therefore does not sort, re-date, or
 * null-check its input: a shape needing any of those is a broken export, rejected at decode rather
 * than reinterpreted here.
 */
object ForecastDaysOfSupplyCalculator {

    /**
     * Days until [availableQuantity] runs out, and the week that happens in, or null when no forecast
     * week is still open and the forecast says nothing about the days ahead.
     *
     * [todayUtc] is passed rather than read from a clock so the walk stays pure; UTC because the
     * forecast's weeks are UTC Mondays.
     */
    fun computeDaysOfSupplyFromForecast(
        availableQuantity: Long,
        forecast: OptionWeeklyDemandForecast,
        todayUtc: LocalDate,
    ): ForecastDaysOfSupplyResult? {
        val openWeeks = forecast.weeksNotEndedBy(todayUtc)
        if (openWeeks.isEmpty()) return null

        if (availableQuantity <= 0) {
            return forecastResult(daysOfSupply = 0.0, stockoutWeekStart = openWeeks.first().weekStart)
        }

        // A forecast anchored after today predicts nothing about the days in between, so they pass
        // without depleting stock. Folding them into the first week instead would charge that
        // week's demand to days it does not cover and call the stockout early by the lead time.
        var days = ChronoUnit.DAYS.between(todayUtc, openWeeks.first().weekStart)
            .coerceAtLeast(0L)
            .toDouble()
        var remaining = availableQuantity.toDouble()

        for (week in openWeeks) {
            // Only the part of the week that has not already happened can still consume stock.
            val openDays = DAYS_PER_WEEK - elapsedDaysIn(week.weekStart, todayUtc)
            val demandInOpenDays = week.weeklyUnits * (openDays / DAYS_PER_WEEK)
            if (demandInOpenDays > remaining) {
                val dailyRate = week.weeklyUnits / DAYS_PER_WEEK
                return forecastResult(
                    daysOfSupply = days + remaining / dailyRate,
                    stockoutWeekStart = week.weekStart,
                )
            }
            remaining -= demandInOpenDays
            days += openDays
        }

        // Stock outlived the whole horizon, so the terminal week's rate stands in for demand past
        // it. A terminal week forecasting no demand extrapolates to no stockout at all, which is
        // absent rather than a number — substituting the trailing rate there would invent a
        // historical tail the forecast explicitly denies.
        val terminalDailyRate = openWeeks.last().weeklyUnits / DAYS_PER_WEEK
        return forecastResult(
            daysOfSupply = if (terminalDailyRate > 0.0) days + remaining / terminalDailyRate else null,
            stockoutWeekStart = null,
        )
    }

    private fun elapsedDaysIn(weekStart: LocalDate, todayUtc: LocalDate): Double =
        ChronoUnit.DAYS.between(weekStart, todayUtc).toDouble().coerceIn(0.0, DAYS_PER_WEEK)

    private fun forecastResult(daysOfSupply: Double?, stockoutWeekStart: LocalDate?): ForecastDaysOfSupplyResult =
        ForecastDaysOfSupplyResult(daysOfSupply = daysOfSupply, stockoutWeekStart = stockoutWeekStart)
}

/**
 * One option's predicted stockout from its forecast weeks.
 *
 * @property daysOfSupply days until stock runs out, or null when the forecast's terminal week has
 *   no demand and so predicts no stockout.
 * @property stockoutWeekStart the forecast week stock is predicted to run out in, or null when it
 *   survives the horizon.
 */
data class ForecastDaysOfSupplyResult(
    val daysOfSupply: Double?,
    val stockoutWeekStart: LocalDate?,
)

/**
 * Which demand curve decided an [InventoryStatusDecision].
 *
 * The names are visible in Snowflake and Datadog, so never rename one.
 */
enum class ForecastDemandSource {
    FORECAST,
    FALLBACK_FLAT,
}

private data class ForecastWeek(val weekStart: LocalDate, val weeklyUnits: Double)

/**
 * A negative week is clamped to zero demand rather than dropped, because dropping it would delete a
 * calendar week from the walk and pull every later week's stockout forward by seven days.
 */
private fun OptionWeeklyDemandForecast.weeksNotEndedBy(todayUtc: LocalDate): List<ForecastWeek> =
    weeklyUnits
        .asSequence()
        .mapIndexed { index, units ->
            ForecastWeek(
                weekStart = firstWeekStart.plusWeeks(index.toLong()),
                weeklyUnits = units.coerceAtLeast(0.0),
            )
        }
        .filter { it.weekStart.plusWeeks(1).isAfter(todayUtc) }
        .toList()
