package com.faire.catalogs.inventory.api

import java.time.LocalDate

/**
 * A per-option unit demand forecast published by Data Science.
 *
 * [weeklyUnits] is kept as the bare ordered series it is stored as: index `i` forecasts the week
 * starting `firstWeekStart.plusWeeks(i)`. Consumers walk the series and derive each week's start
 * from its index rather than looking dates up.
 */
data class OptionWeeklyDemandForecast(
    val firstWeekStart: LocalDate,
    val weeklyUnits: List<Double>,
    val asOfWeek: LocalDate,
    val modelVersion: String,
)
