package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.WeekOfDayWords
import com.faire.shop_integration.link.brand.preorder_sync.date.WeekOfDayWordsByLocale

private const val WEEK_OF_PHRASE_WORD_COUNT = 2

/**
 * "Week of" followed by a day, in any supported language: "week of May 12", "semaine du 12 mai", "Woche vom 12. Mai".
 * The seven days starting on that day.
 */
internal object WeekOfDayPatternMatcher : DatePatternMatcher {
    private val DAY_PATTERNS: List<DatePatternMatcher> = listOf(
        DayMonthYearPatternMatcher,
        MonthDayYearPatternMatcher,
        YearMonthDayPatternMatcher,
        NumericDayMonthYearPatternMatcher,
        MonthDayWithoutYearPatternMatcher,
        DayMonthWithoutYearPatternMatcher,
    )

    private val wordsInEveryLanguage: Collection<WeekOfDayWords> =
        WeekOfDayWordsByLocale.WEEK_OF_DAY_WORDS_BY_LOCALE.values

    private val wordsMeaningWeek: Set<String> = wordsMeaningWeekInEveryLanguage()
    private val fillers: Set<String> = fillersInEveryLanguage()

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val weekOfWordCount = matchWeekOfPhraseAt(words, index) ?: return null
        val dayIndex = index + weekOfWordCount
        val dayMatch = DAY_PATTERNS.firstNotNullOfOrNull { pattern -> pattern.matchAt(words, dayIndex, context) }
            ?: return null

        val weekStart = dayMatch.interval?.start ?: return null
        return dayMatch.copy(
            matchedWordCount = weekOfWordCount + dayMatch.matchedWordCount,
            interval = DateInterval(start = weekStart, end = weekStart.plusWeeks(1).minusDays(1)),
            patternName = PreorderDatePatternName.WEEK_OF_DAY,
        )
    }

    private fun matchWeekOfPhraseAt(words: List<String>, index: Int): Int? {
        if (!isWordMeaningWeek(words.getOrNull(index))) return null
        if (!isFiller(words.getOrNull(index + 1))) return null
        return WEEK_OF_PHRASE_WORD_COUNT
    }

    private fun isWordMeaningWeek(word: String?): Boolean = word != null && word in wordsMeaningWeek

    private fun isFiller(word: String?): Boolean = word != null && word in fillers

    private fun wordsMeaningWeekInEveryLanguage(): Set<String> =
        normalized(wordsInEveryLanguage.flatMap { languageWords -> languageWords.wordsMeaningWeek })

    private fun fillersInEveryLanguage(): Set<String> =
        normalized(wordsInEveryLanguage.flatMap { languageWords -> languageWords.fillers })

    private fun normalized(words: List<String>): Set<String> = words.flatMap(PreorderTextNormalizer::words).toSet()
}
