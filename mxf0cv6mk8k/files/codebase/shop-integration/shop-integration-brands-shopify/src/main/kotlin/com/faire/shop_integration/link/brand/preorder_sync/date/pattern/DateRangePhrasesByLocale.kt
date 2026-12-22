package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.localization.LocaleKey
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer

/** The normalized words a date range phrase puts before its start date and between its two dates. */
internal data class DateRangePhrase(
    val wordsBeforeStartDate: List<String>,
    val wordsBetweenDates: List<String>,
)

internal object DateRangePhrasesByLocale {
    private const val START_DATE_PLACEHOLDER = "{start}"
    private const val END_DATE_PLACEHOLDER = "{end}"

    private val PHRASE_TEMPLATES_BY_LOCALE: Map<LocaleKey, List<String>> = mapOf(
        LocaleKey.ENGLISH to listOf(
            "{start} to {end}",
            "{start} through {end}",
            "{start} thru {end}",
            "{start} until {end}",
            "{start} till {end}",
            "{start} til {end}",
            "between {start} and {end}",
        ),
        LocaleKey.FRENCH to listOf(
            "{start} à {end}",
            "{start} au {end}",
            "{start} jusqu'au {end}",
            "{start} jusqu'à {end}",
            "entre {start} et {end}",
        ),
        LocaleKey.GERMAN to listOf("{start} bis {end}", "zwischen {start} und {end}"),
        LocaleKey.SPANISH to listOf(
            "{start} a {end}",
            "{start} al {end}",
            "{start} hasta {end}",
            "entre {start} y {end}",
        ),
        LocaleKey.ITALIAN to listOf(
            "{start} a {end}",
            "{start} al {end}",
            "{start} fino a {end}",
            "{start} fino al {end}",
            "tra {start} e {end}",
            "fra {start} e {end}",
        ),
        LocaleKey.PORTUGUESE to listOf("{start} a {end}", "{start} até {end}", "entre {start} e {end}"),
        LocaleKey.DUTCH to listOf(
            "{start} tot {end}",
            "{start} t/m {end}",
            "{start} tot en met {end}",
            "tussen {start} en {end}",
        ),
        LocaleKey.SWEDISH to listOf("{start} till {end}", "mellan {start} och {end}"),
        LocaleKey.DANISH to listOf("{start} til {end}", "mellem {start} og {end}"),
        LocaleKey.POLISH to listOf("{start} do {end}", "między {start} a {end}", "między {start} i {end}"),
    )

    private val LANGUAGE_INDEPENDENT_PHRASE_TEMPLATES: List<String> = listOf("{start} {end}")

    /**
     * Every phrase in every language, longest first so a longer phrase is never cut short by a shorter one. Two dates
     * with nothing between them, which is how a dash looks after normalization, come last.
     */
    val PHRASES_ORDERED_LONGEST_FIRST: List<DateRangePhrase> = PHRASE_TEMPLATES_BY_LOCALE.values
        .asSequence()
        .flatten()
        .plus(LANGUAGE_INDEPENDENT_PHRASE_TEMPLATES)
        .map(::toDateRangePhrase)
        .distinct()
        .sortedByDescending { phrase -> phrase.wordsBeforeStartDate.size + phrase.wordsBetweenDates.size }
        .toList()

    private fun toDateRangePhrase(template: String): DateRangePhrase {
        val textBetweenDates = template.substringAfter(START_DATE_PLACEHOLDER).substringBefore(END_DATE_PLACEHOLDER)
        return DateRangePhrase(
            wordsBeforeStartDate = PreorderTextNormalizer.words(template.substringBefore(START_DATE_PLACEHOLDER)),
            wordsBetweenDates = PreorderTextNormalizer.words(textBetweenDates),
        )
    }
}
