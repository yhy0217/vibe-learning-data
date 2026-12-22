package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

/**
 * Two numbers then a year: "03 04 2027" from 03/04/2027 or 03.04.2027. [NumericDayMonthResolver] picks which number is
 * the day and which is the month.
 */
internal object NumericDayMonthYearPatternMatcher : DatePatternMatcher {
    private const val MATCH_WORD_COUNT = 3

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val firstNumber = words.getOrNull(index)?.let(DateWordParser::parsePlainNumber) ?: return null
        val secondNumber = words.getOrNull(index + 1)?.let(DateWordParser::parsePlainNumber) ?: return null

        val year = words.getOrNull(index + 2)?.let { DateWordParser.parseYear(it, context.acceptedYears) }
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
            patternName = PreorderDatePatternName.NUMERIC_DAY_MONTH_YEAR,
        )
    }
}
