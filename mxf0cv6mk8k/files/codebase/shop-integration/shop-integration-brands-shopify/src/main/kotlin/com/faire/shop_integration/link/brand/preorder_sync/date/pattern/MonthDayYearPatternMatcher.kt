package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval

/** A month name, a day and a year: "march 1 2027" from "March 1, 2027", or "march 1st 2027". */
internal object MonthDayYearPatternMatcher : DatePatternMatcher {
    private const val MATCH_WORD_COUNT = 3

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val month = words.getOrNull(index)?.let(DateWordParser::parseMonthName) ?: return null

        val day = words.getOrNull(index + 1)?.let(DateWordParser::parseDay) ?: return null

        val year = words.getOrNull(index + 2)?.let { DateWordParser.parseYear(it, context.acceptedYears) }
            ?: return null

        val interval = DateInterval.ofDayOrNull(year = year, month = month, day = day) ?: return null

        return DatePatternMatch(
            matchedWordCount = MATCH_WORD_COUNT,
            interval = interval,
            patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
        )
    }
}
