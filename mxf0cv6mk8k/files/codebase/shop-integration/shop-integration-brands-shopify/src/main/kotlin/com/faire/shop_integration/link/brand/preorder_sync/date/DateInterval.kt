package com.faire.shop_integration.link.brand.preorder_sync.date

import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal data class DateInterval(val start: LocalDate, val end: LocalDate) {
    init {
        require(!end.isBefore(start)) { "Date interval end $end is before start $start" }
    }

    val days: Long
        get() = ChronoUnit.DAYS.between(start, end)

    fun endsOnOrAfter(day: LocalDate): Boolean = !end.isBefore(day)

    fun startingNoEarlierThan(day: LocalDate): DateInterval =
        if (start.isBefore(day)) copy(start = day) else this

    companion object {
        fun ofDay(day: LocalDate): DateInterval = DateInterval(start = day, end = day)

        /** The one-day interval for [day] of [month] in [year], or null when that day does not exist. */
        fun ofDayOrNull(year: Int, month: Month, day: Int): DateInterval? =
            YearMonth.of(year, month).takeIf { it.isValidDay(day) }?.let { ofDay(it.atDay(day)) }

        fun ofMonth(month: YearMonth): DateInterval =
            DateInterval(start = month.atDay(1), end = month.atEndOfMonth())
    }
}
