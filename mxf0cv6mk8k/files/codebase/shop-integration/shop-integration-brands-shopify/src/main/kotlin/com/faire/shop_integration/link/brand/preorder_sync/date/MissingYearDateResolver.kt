package com.faire.shop_integration.link.brand.preorder_sync.date

import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

internal object MissingYearDateResolver {
    /** [day] of [month] in the year from [resolveYear], or null when that day does not exist in that year. */
    fun resolveDateForMonthAndDayWithoutYear(month: Month, day: Int, today: LocalDate): DateInterval? {
        if (day !in 1..month.maxLength()) return null
        return DateInterval.ofDayOrNull(year = resolveYear(month, today), month = month, day = day)
    }

    /** The whole of [month] in the year from [resolveYear]. */
    fun resolveDateForMonthWithoutDayAndYear(month: Month, today: LocalDate): DateInterval =
        DateInterval.ofMonth(YearMonth.of(resolveYear(month, today), month))

    /**
     * The most recent occurrence of the current or previous month, so a date the brand has not updated reads as past
     * rather than a year ahead; otherwise the next occurrence of the month.
     */
    private fun resolveYear(month: Month, today: LocalDate): Int {
        val isPreviousMonth = month == today.month.minus(1)
        return when {
            isPreviousMonth && today.month == Month.JANUARY -> today.year - 1
            isPreviousMonth || month >= today.month -> today.year
            else -> today.year + 1
        }
    }
}
