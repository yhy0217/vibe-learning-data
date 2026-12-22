package com.faire.shop_integration.link.brand.preorder_sync.date

import java.time.LocalDate
import java.time.YearMonth

private const val DAYS_IN_WEEK = 7L

/**
 * A part of a month that a brand names instead of a day, such as "early March" or "2nd week of March". A null
 * [rangeStartDay] starts the range a week before the month ends, and a null [rangeEndDay] ends it on the month's last
 * day.
 */
internal enum class RangeInMonth(private val rangeStartDay: Int?, private val rangeEndDay: Int?) {
    EARLY(rangeStartDay = 1, rangeEndDay = 10),
    MID(rangeStartDay = 11, rangeEndDay = 20),
    LATE(rangeStartDay = 21, rangeEndDay = null),
    FIRST_WEEK(rangeStartDay = 1, rangeEndDay = 7),
    SECOND_WEEK(rangeStartDay = 8, rangeEndDay = 14),
    THIRD_WEEK(rangeStartDay = 15, rangeEndDay = 21),
    FOURTH_WEEK(rangeStartDay = 22, rangeEndDay = 28),
    LAST_WEEK(rangeStartDay = null, rangeEndDay = null),
    ;

    fun rangeStartIn(month: YearMonth): LocalDate =
        rangeStartDay?.let(month::atDay) ?: month.atEndOfMonth().minusDays(DAYS_IN_WEEK - 1)

    fun rangeEndIn(month: YearMonth): LocalDate = rangeEndDay?.let(month::atDay) ?: month.atEndOfMonth()
}
