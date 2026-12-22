package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.NumericDateOrder
import java.time.LocalDate

/** Additional information needed to match a date pattern. */
internal data class DatePatternContext(
    val today: LocalDate,
    val acceptedYears: IntRange,
    val numericDateOrder: NumericDateOrder,
)

/** Why a date that matches a pattern is not valid. */
internal enum class DatePatternIssue {
    RANGE_END_BEFORE_START,
}

internal enum class PreorderDatePatternName {
    DATE_RANGE,
    RANGES_IN_MONTH,
    WEEK_OF_DAY,
    DAY_MONTH_YEAR,
    MONTH_DAY_YEAR,
    YEAR_MONTH_DAY,
    MONTH_YEAR,
    NUMERIC_DAY_MONTH_YEAR,
    NUMERIC_DAY_MONTH_TWO_DIGIT_YEAR,
    MONTH_DAY_WITHOUT_YEAR,
    DAY_MONTH_WITHOUT_YEAR,
    MONTH_WITHOUT_YEAR,
}

/**
 * The possible range of dates that match the date pattern, or the [issue] that kept the words from being a date.
 * [isYearInferred] is true when the text gives no explicit year, so the most likely year is set based on when the
 * month last occurred or next occurs. [patternName] is the pattern that read the words.
 */
internal data class DatePatternMatch(
    val matchedWordCount: Int,
    val interval: DateInterval?,
    val patternName: PreorderDatePatternName,
    val issue: DatePatternIssue? = null,
    val isYearInferred: Boolean = false,
)

internal interface DatePatternMatcher {
    /** The match starting at [index], or null when the words there do not fit this pattern. */
    fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch?
}
