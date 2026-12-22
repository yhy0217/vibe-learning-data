package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.FalseMonthNameDetector
import com.faire.shop_integration.link.brand.preorder_sync.date.MissingYearDateResolver

/**
 * A month name on its own, from "Ships in March" or "(Versand im März)": the whole month. Never when a day or a
 * four-digit number sits next to it, with or without a filler word, so "March 1 2019", "March 2019" and "30 feb" are
 * not read as a whole month. Never a word that only looks like a month name, so "in may take 2 weeks" is not read as
 * May.
 */
internal object MonthWithoutYearPatternMatcher : DatePatternMatcher {
    private const val MATCH_WORD_COUNT = 1

    override fun matchAt(words: List<String>, index: Int, context: DatePatternContext): DatePatternMatch? {
        val month = words.getOrNull(index)?.let(DateWordParser::parseMonthName) ?: return null

        if (isDayOrYear(nearestNonFillerWord(words, index, direction = -1))) return null
        if (isDayOrYear(nearestNonFillerWord(words, index, direction = 1))) return null
        if (FalseMonthNameDetector.isFalseMonthNameAt(words, index)) return null

        return DatePatternMatch(
            matchedWordCount = MATCH_WORD_COUNT,
            interval = MissingYearDateResolver.resolveDateForMonthWithoutDayAndYear(month = month, today = context.today),
            patternName = PreorderDatePatternName.MONTH_WITHOUT_YEAR,
            isYearInferred = true,
        )
    }

    private fun nearestNonFillerWord(words: List<String>, index: Int, direction: Int): String? {
        val adjacentWord = words.getOrNull(index + direction)
        return if (DateWordParser.isFiller(adjacentWord)) words.getOrNull(index + 2 * direction) else adjacentWord
    }

    private fun isDayOrYear(word: String?): Boolean =
        word != null && (DateWordParser.parseDay(word) != null || DateWordParser.isFourDigitNumber(word))
}
