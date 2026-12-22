package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.NumericDateOrder

/**
 * Picks the day two numbers name in a numeric date, using only the brand's numeric date order. There is no date when
 * the numbers are not a valid day in that order, even when the other order would give one, so every numeric date is
 * read the same way.
 */
internal object NumericDayMonthResolver {
    fun resolve(
        firstNumber: Int,
        secondNumber: Int,
        year: Int,
        numericDateOrder: NumericDateOrder,
    ): DateInterval? {
        return when (numericDateOrder) {
            NumericDateOrder.DAY_FIRST -> toSingleDayDateIntervalOrNull(
                year = year,
                monthNumber = secondNumber,
                day = firstNumber,
            )
            NumericDateOrder.MONTH_FIRST -> toSingleDayDateIntervalOrNull(
                year = year,
                monthNumber = firstNumber,
                day = secondNumber,
            )
        }
    }

    private fun toSingleDayDateIntervalOrNull(year: Int, monthNumber: Int, day: Int): DateInterval? {
        val month = DateWordParser.parseMonthNumber(monthNumber) ?: return null
        return DateInterval.ofDayOrNull(year = year, month = month, day = day)
    }
}
