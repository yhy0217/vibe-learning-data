package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.localization.LocaleKey
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer

/**
 * Tells a word that only looks like a month name apart from the month, by the words around it: "may" followed by a
 * verb, as in "may take 2 weeks", is the verb, not the month May, unless a word that leads into a date comes right
 * before it, as in "Ships in May, ship dates vary" or "mid May". A day number is not such a word, so "Orders of 10 may
 * take 2 weeks" has no date.
 */
internal object FalseMonthNameDetector {
    private data class FalseMonthNameWords(
        val dateCuesBefore: Set<String>,
        val nonMonthWordsAfter: Set<String>,
    )

    private val ENGLISH_DATE_CUES_BEFORE_MONTH: Set<String> = buildSet {
        val englishRangesInMonthWords =
            RangesInMonthWordsByLocale.RANGES_IN_MONTH_WORDS_BY_LOCALE.getValue(LocaleKey.ENGLISH)
        addAll(listOf("by", "until", "till", "before", "after", "from", "since", "on", "ships"))
        for (phrase in englishRangesInMonthWords.phrasesByRangeInMonth.values.flatten()) {
            add(PreorderTextNormalizer.words(phrase).last())
        }
        addAll(englishRangesInMonthWords.connectors)
        addAll(englishRangesInMonthWords.fillers)
    }

    private val FALSE_MONTH_NAME_WORDS_BY_MONTH_WORD: Map<String, FalseMonthNameWords> = mapOf(
        "may" to FalseMonthNameWords(
            dateCuesBefore = ENGLISH_DATE_CUES_BEFORE_MONTH,
            nonMonthWordsAfter = setOf(
                "be",
                "have",
                "not",
                "also",
                "still",
                "take",
                "ship",
                "arrive",
                "vary",
                "change",
                "differ",
                "need",
                "require",
                "close",
                "sell",
                "apply",
                "include",
                "experience",
                "come",
                "run",
                "cause",
                "contain",
                "appear",
                "delay",
                "slip",
                "end",
                "start",
                "increase",
                "occur",
                "happen",
                "get",
                "receive",
                "see",
                "want",
                "look",
                "show",
            ),
        ),
    )

    fun isFalseMonthNameAt(words: List<String>, index: Int): Boolean {
        val falseMonthNameWords = FALSE_MONTH_NAME_WORDS_BY_MONTH_WORD[words.getOrNull(index)] ?: return false
        if (words.getOrNull(index - 1) in falseMonthNameWords.dateCuesBefore) return false
        return words.getOrNull(index + 1) in falseMonthNameWords.nonMonthWordsAfter
    }
}
