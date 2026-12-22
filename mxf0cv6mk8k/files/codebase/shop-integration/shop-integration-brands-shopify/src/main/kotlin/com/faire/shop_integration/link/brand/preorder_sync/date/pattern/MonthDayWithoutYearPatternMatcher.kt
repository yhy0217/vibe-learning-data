package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.MissingYearDateResolver

/** "dec 5" or "may 5"; never when a four-digit number follows ("march 1 2019"). */
internal object MonthDayWithoutYearPatternMatcher : DatePatternMatcher {
    private const val MATCH_WORD_COUNT = 2

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val month = words.getOrNull(index)?.let(DateWordParser::parseMonthName) ?: return null

        val day = words.getOrNull(index + 1)?.let(DateWordParser::parseDay) ?: return null

        if (DateWordParser.isFourDigitNumber(words.getOrNull(index + 2))) return null

        val interval = MissingYearDateResolver.resolveDateForMonthAndDayWithoutYear(
            month = month,
            day = day,
            today = context.today,
        ) ?: return null
        return DatePatternMatch(
            matchedWordCount = MATCH_WORD_COUNT,
            interval = interval,
            patternName = PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR,
            isYearInferred = true,
        )
    }
}
