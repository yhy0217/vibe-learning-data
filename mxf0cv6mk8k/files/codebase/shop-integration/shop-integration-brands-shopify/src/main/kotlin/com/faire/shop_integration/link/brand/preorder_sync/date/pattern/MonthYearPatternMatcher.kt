package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import java.time.YearMonth

/**
 * A month name and a year, the year optionally after a filler word: "march 2027", "mar 2027" or "marzo de 2027", the
 * whole month.
 */
internal object MonthYearPatternMatcher : DatePatternMatcher {
    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val month = words.getOrNull(index)?.let(DateWordParser::parseMonthName) ?: return null

        var yearIndex = index + 1
        if (DateWordParser.isFiller(words.getOrNull(yearIndex))) yearIndex++
        val year = words.getOrNull(yearIndex)?.let { DateWordParser.parseYear(it, context.acceptedYears) }
            ?: return null

        return DatePatternMatch(
            matchedWordCount = yearIndex - index + 1,
            interval = DateInterval.ofMonth(YearMonth.of(year, month)),
            patternName = PreorderDatePatternName.MONTH_YEAR,
        )
    }
}
