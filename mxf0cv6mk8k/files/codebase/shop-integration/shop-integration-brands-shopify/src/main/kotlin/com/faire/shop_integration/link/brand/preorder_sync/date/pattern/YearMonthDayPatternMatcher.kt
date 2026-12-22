package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval

/** A year, a month number and a day: "2027 03 01" from 2027-03-01, which is never ambiguous. */
internal object YearMonthDayPatternMatcher : DatePatternMatcher {
    private const val MATCH_WORD_COUNT = 3

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val year = words.getOrNull(index)?.let { DateWordParser.parseYear(it, context.acceptedYears) } ?: return null

        val month = words.getOrNull(index + 1)
            ?.let(DateWordParser::parsePlainNumber)
            ?.let(DateWordParser::parseMonthNumber)
            ?: return null

        val day = words.getOrNull(index + 2)?.let(DateWordParser::parseDay) ?: return null

        val interval = DateInterval.ofDayOrNull(year = year, month = month, day = day) ?: return null

        return DatePatternMatch(
            matchedWordCount = MATCH_WORD_COUNT,
            interval = interval,
            patternName = PreorderDatePatternName.YEAR_MONTH_DAY,
        )
    }
}
