package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.localization.LocaleKey

/** The words one language uses for "week of" before a day: "week of May 12", "semaine du 12 mai". */
internal data class WeekOfDayWords(
    val wordsMeaningWeek: List<String>,
    val fillers: List<String>,
)

internal object WeekOfDayWordsByLocale {
    val WEEK_OF_DAY_WORDS_BY_LOCALE: Map<LocaleKey, WeekOfDayWords> = mapOf(
        LocaleKey.ENGLISH to WeekOfDayWords(wordsMeaningWeek = listOf("week"), fillers = listOf("of")),
        LocaleKey.FRENCH to WeekOfDayWords(wordsMeaningWeek = listOf("semaine"), fillers = listOf("du", "de")),
        LocaleKey.GERMAN to WeekOfDayWords(wordsMeaningWeek = listOf("Woche"), fillers = listOf("vom", "von")),
        LocaleKey.ITALIAN to WeekOfDayWords(
            wordsMeaningWeek = listOf("settimana"),
            fillers = listOf("del", "dal", "di"),
        ),
        LocaleKey.SPANISH to WeekOfDayWords(wordsMeaningWeek = listOf("semana"), fillers = listOf("del", "de")),
        LocaleKey.DUTCH to WeekOfDayWords(wordsMeaningWeek = listOf("week"), fillers = listOf("van")),
        LocaleKey.PORTUGUESE to WeekOfDayWords(wordsMeaningWeek = listOf("semana"), fillers = listOf("de", "do", "da")),
        LocaleKey.SWEDISH to WeekOfDayWords(
            wordsMeaningWeek = listOf("veckan", "vecka"),
            fillers = listOf("från", "av"),
        ),
        LocaleKey.DANISH to WeekOfDayWords(wordsMeaningWeek = listOf("uge", "ugen"), fillers = listOf("fra", "af")),
        LocaleKey.POLISH to WeekOfDayWords(wordsMeaningWeek = listOf("tydzień", "tygodniu"), fillers = listOf("od")),
    )
}
