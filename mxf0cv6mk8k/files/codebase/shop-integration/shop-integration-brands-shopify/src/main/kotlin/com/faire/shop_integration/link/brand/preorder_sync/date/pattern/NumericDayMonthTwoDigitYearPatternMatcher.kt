package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

/**
 * Two numbers then a two-digit year: "1 20 26" from 1/20/26 or 1.20.26, where 26 means 2026.
 * [NumericDayMonthResolver] picks which number is the day and which is the month, the same as for a four-digit year.
 */
internal object NumericDayMonthTwoDigitYearPatternMatcher : DatePatternMatcher {
    private const val MATCH_WORD_COUNT = 3

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val firstNumber = words.getOrNull(index)?.let(DateWordParser::parsePlainNumber) ?: return null
        val secondNumber = words.getOrNull(index + 1)?.let(DateWordParser::parsePlainNumber) ?: return null

        val year = words.getOrNull(index + 2)?.let { DateWordParser.parseTwoDigitYear(it, context.acceptedYears) }
            ?: return null

        val interval = NumericDayMonthResolver.resolve(
            firstNumber = firstNumber,
            secondNumber = secondNumber,
            year = year,
            numericDateOrder = context.numericDateOrder,
        ) ?: return null

        return DatePatternMatch(
            matchedWordCount = MATCH_WORD_COUNT,
            interval = interval,
            patternName = PreorderDatePatternName.NUMERIC_DAY_MONTH_TWO_DIGIT_YEAR,
        )
    }
}
