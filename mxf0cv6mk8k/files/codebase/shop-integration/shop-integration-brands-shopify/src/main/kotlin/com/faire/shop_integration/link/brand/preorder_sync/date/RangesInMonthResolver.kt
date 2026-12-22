package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer

/**
 * A range in a month, or two joined together as in "mid to late August", where "mid" and "late" are each a range, plus
 * the index after the last range and any filler word that follows it, such as "de" in "mediados de marzo".
 */
internal data class RangesInMonthMatch(
    val firstRangeInMonth: RangeInMonth,
    val lastRangeInMonth: RangeInMonth,
    val indexAfterLastRange: Int,
)

private data class SingleRangeMatch(val rangeInMonth: RangeInMonth, val endIndex: Int)

internal object RangesInMonthResolver {
    private val WEEKS_IN_ORDER = listOf(
        RangeInMonth.FIRST_WEEK,
        RangeInMonth.SECOND_WEEK,
        RangeInMonth.THIRD_WEEK,
        RangeInMonth.FOURTH_WEEK,
    )
    private val WEEK_NUMBER_WITH_OPTIONAL_ORDINAL = Regex("([1-${WEEKS_IN_ORDER.size}])(st|nd|rd|th|re|er|e|a|o)?")

    private val wordsInEveryLanguage: Collection<RangesInMonthWords> =
        RangesInMonthWordsByLocale.RANGES_IN_MONTH_WORDS_BY_LOCALE.values

    private val rangeInMonthByPhrase: Map<List<String>, RangeInMonth> = rangeInMonthByPhraseInEveryLanguage()
    private val longestPhraseLength: Int = rangeInMonthByPhrase.keys.maxOf { it.size }
    private val wordsMeaningWeek: Set<String> = wordsMeaningWeekInEveryLanguage()
    private val connectors: Set<String> = connectorsInEveryLanguage()
    private val fillers: Set<String> = fillersInEveryLanguage()

    /**
     * A part of a month starting at [index], or two joined into a range, followed by any filler before the month, as
     * in "end of April", "second week of May", "2nd week of May", "mid to late October", "mi à fin mars" and
     * "a mediados de junio".
     */
    fun rangesInMonthAt(words: List<String>, index: Int): RangesInMonthMatch? {
        val startRangeMatch = matchSingleRangeByPhraseAt(words, index) ?: return null
        val lastRangeIndex = if (isConnector(words.getOrNull(startRangeMatch.endIndex))) {
            startRangeMatch.endIndex + 1
        } else {
            startRangeMatch.endIndex
        }
        val lastRangeMatch = matchSingleRangeByPhraseAt(words, lastRangeIndex) ?: startRangeMatch
        val indexAfterLastRange = if (isFiller(words.getOrNull(lastRangeMatch.endIndex))) {
            lastRangeMatch.endIndex + 1
        } else {
            lastRangeMatch.endIndex
        }
        return RangesInMonthMatch(
            firstRangeInMonth = startRangeMatch.rangeInMonth,
            lastRangeInMonth = lastRangeMatch.rangeInMonth,
            indexAfterLastRange = indexAfterLastRange,
        )
    }

    /**
     * Tries the longest phrase first, so a multi-word phrase such as "end of" wins over any shorter phrase it
     * starts with.
     */
    private fun matchSingleRangeByPhraseAt(words: List<String>, index: Int): SingleRangeMatch? {
        for (length in longestPhraseLength downTo 1) {
            if (index + length > words.size) continue
            val rangeInMonth = rangeInMonthByPhrase[words.subList(index, index + length)] ?: continue
            return SingleRangeMatch(rangeInMonth = rangeInMonth, endIndex = index + length)
        }
        return numberedWeekAt(words, index)
    }

    private fun numberedWeekAt(words: List<String>, index: Int): SingleRangeMatch? {
        val weekNumber = words.getOrNull(index)?.let(::parseWeekNumber) ?: return null
        if (!isWordMeaningWeek(words.getOrNull(index + 1))) return null
        return SingleRangeMatch(rangeInMonth = WEEKS_IN_ORDER[weekNumber - 1], endIndex = index + 2)
    }

    private fun parseWeekNumber(word: String): Int? =
        WEEK_NUMBER_WITH_OPTIONAL_ORDINAL.matchEntire(word)?.groupValues?.get(1)?.toInt()

    private fun isWordMeaningWeek(word: String?): Boolean = word != null && word in wordsMeaningWeek

    private fun isConnector(word: String?): Boolean = word != null && word in connectors

    private fun isFiller(word: String?): Boolean = word != null && word in fillers

    private fun rangeInMonthByPhraseInEveryLanguage(): Map<List<String>, RangeInMonth> {
        val rangesInMonthByPhrase = (rangePhrasesInEveryLanguage() + weekOrdinalPhrasesInEveryLanguage()).groupBy(
            keySelector = { (phrase, _) -> phrase },
            valueTransform = { (_, rangeInMonth) -> rangeInMonth },
        )
        return rangesInMonthByPhrase
            .mapValues { (_, rangesInMonth) -> rangesInMonth.toSet() }
            .filterValues { rangesInMonth -> rangesInMonth.size == 1 }
            .mapValues { (_, rangesInMonth) -> rangesInMonth.single() }
    }

    private fun rangePhrasesInEveryLanguage(): List<Pair<List<String>, RangeInMonth>> =
        wordsInEveryLanguage.flatMap(::rangePhrases)

    private fun weekOrdinalPhrasesInEveryLanguage(): List<Pair<List<String>, RangeInMonth>> =
        wordsInEveryLanguage.flatMap(::weekOrdinalPhrases)

    private fun rangePhrases(languageWords: RangesInMonthWords): List<Pair<List<String>, RangeInMonth>> {
        return languageWords.phrasesByRangeInMonth.flatMap { (rangeInMonth, phrases) ->
            phrases.map { phrase -> PreorderTextNormalizer.words(phrase) to rangeInMonth }
        }
    }

    private fun weekOrdinalPhrases(languageWords: RangesInMonthWords): List<Pair<List<String>, RangeInMonth>> {
        return languageWords.weekOrdinalsByRangeInMonth.flatMap { (rangeInMonth, ordinals) ->
            ordinals.flatMap { ordinal ->
                languageWords.wordsMeaningWeek.map { wordMeaningWeek ->
                    PreorderTextNormalizer.words("$ordinal $wordMeaningWeek") to rangeInMonth
                }
            }
        }
    }

    private fun wordsMeaningWeekInEveryLanguage(): Set<String> =
        normalized(wordsInEveryLanguage.flatMap { languageWords -> languageWords.wordsMeaningWeek })

    private fun connectorsInEveryLanguage(): Set<String> =
        normalized(wordsInEveryLanguage.flatMap { languageWords -> languageWords.connectors })

    private fun fillersInEveryLanguage(): Set<String> =
        normalized(wordsInEveryLanguage.flatMap { languageWords -> languageWords.fillers })

    private fun normalized(words: List<String>): Set<String> = words.flatMap(PreorderTextNormalizer::words).toSet()
}
