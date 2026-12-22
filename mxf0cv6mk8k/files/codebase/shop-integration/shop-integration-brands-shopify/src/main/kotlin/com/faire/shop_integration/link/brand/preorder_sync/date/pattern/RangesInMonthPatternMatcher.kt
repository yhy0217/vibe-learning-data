package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.RangeInMonth
import com.faire.shop_integration.link.brand.preorder_sync.date.RangesInMonthMatch
import com.faire.shop_integration.link.brand.preorder_sync.date.RangesInMonthResolver
import java.time.YearMonth

/**
 * A part of a month, or a range of two parts, before a month name and an optional year: "early March", "mid-March
 * 2027", "end of April", "2nd week of December", "mid to late October", "fin mars", "a mediados de octubre". The month
 * and year are read by the month patterns, then narrowed to the days each part covers in [RangeInMonth].
 */
internal object RangesInMonthPatternMatcher : DatePatternMatcher {
    private val MONTH_PATTERNS: List<DatePatternMatcher> = listOf(
        MonthYearPatternMatcher,
        MonthWithoutYearPatternMatcher,
    )

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val rangesInMonthMatch = RangesInMonthResolver.rangesInMonthAt(words, index) ?: return null
        val indexAfterLastRange = rangesInMonthMatch.indexAfterLastRange
        val monthMatch = MONTH_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.matchAt(words, indexAfterLastRange, context)
        } ?: return null

        val narrowedInterval = narrowToRangesInMonth(
            monthInterval = monthMatch.interval ?: return null,
            rangesInMonthMatch = rangesInMonthMatch,
        ) ?: return null

        return monthMatch.copy(
            matchedWordCount = monthMatch.matchedWordCount + indexAfterLastRange - index,
            interval = narrowedInterval,
            patternName = PreorderDatePatternName.RANGES_IN_MONTH,
        )
    }

    private fun narrowToRangesInMonth(
        monthInterval: DateInterval,
        rangesInMonthMatch: RangesInMonthMatch,
    ): DateInterval? {
        val month = YearMonth.from(monthInterval.start)
        val start = rangesInMonthMatch.firstRangeInMonth.rangeStartIn(month)
        if (rangesInMonthMatch.lastRangeInMonth.rangeStartIn(month).isBefore(start)) return null
        return DateInterval(start = start, end = rangesInMonthMatch.lastRangeInMonth.rangeEndIn(month))
    }
}
