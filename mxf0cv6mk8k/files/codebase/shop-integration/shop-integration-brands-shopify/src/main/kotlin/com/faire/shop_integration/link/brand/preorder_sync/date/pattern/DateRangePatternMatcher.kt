package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

/**
 * Two complete dates in a range phrase from [DateRangePhrasesByLocale] or joined by a dash: "march to april",
 * "between march and april", "mar 1 apr 15". Both dates are read with [BOUNDARY_DATE_PATTERNS], longest first so a date
 * is never cut short, and [DatePatternMatchCombiner] joins them into one match.
 */
internal object DateRangePatternMatcher : DatePatternMatcher {
    private val BOUNDARY_DATE_PATTERNS: List<DatePatternMatcher> = listOf(
        RangesInMonthPatternMatcher,
        DayMonthYearPatternMatcher,
        MonthDayYearPatternMatcher,
        YearMonthDayPatternMatcher,
        MonthYearPatternMatcher,
        NumericDayMonthYearPatternMatcher,
        MonthDayWithoutYearPatternMatcher,
        DayMonthWithoutYearPatternMatcher,
        MonthWithoutYearPatternMatcher,
    )

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? =
        DateRangePhrasesByLocale.PHRASES_ORDERED_LONGEST_FIRST.firstNotNullOfOrNull { phrase ->
            tryMatchDateRangePhraseAt(words, index, context, phrase)
        }

    private fun tryMatchDateRangePhraseAt(
        words: List<String>,
        index: Int,
        context: DatePatternContext,
        phrase: DateRangePhrase,
    ): DatePatternMatch? {
        if (!words.hasWordsAt(index, phrase.wordsBeforeStartDate)) return null

        val startDateIndex = index + phrase.wordsBeforeStartDate.size
        val startDateMatch = matchDateBoundaryAt(words, startDateIndex, context) ?: return null
        val indexAfterStartDate = startDateIndex + startDateMatch.matchedWordCount

        // Skips connector words such as "to" or "until" between the start and end dates.
        if (!words.hasWordsAt(indexAfterStartDate, phrase.wordsBetweenDates)) return null

        val endDateIndex = indexAfterStartDate + phrase.wordsBetweenDates.size
        val endDateMatch = matchDateBoundaryAt(words, endDateIndex, context) ?: return null

        return DatePatternMatchCombiner.combineIntoDateRange(
            startDateMatch = startDateMatch,
            endDateMatch = endDateMatch,
            matchedWordCount = endDateIndex + endDateMatch.matchedWordCount - index,
        )
    }

    private fun matchDateBoundaryAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? =
        BOUNDARY_DATE_PATTERNS.firstNotNullOfOrNull { pattern -> pattern.matchAt(words, index, context) }

    private fun List<String>.hasWordsAt(index: Int, expectedWords: List<String>): Boolean =
        index + expectedWords.size <= size && subList(index, index + expectedWords.size) == expectedWords
}
