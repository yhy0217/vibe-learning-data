package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.localization.LocaleKey

/**
 * The words one language uses to name part of a month. [connectors] join two parts into one range ("mid to late
 * October"), and [fillers] may sit between a part and the month ("end of March").
 */
internal data class RangesInMonthWords(
    val phrasesByRangeInMonth: Map<RangeInMonth, List<String>>,
    val wordsMeaningWeek: List<String>,
    val weekOrdinalsByRangeInMonth: Map<RangeInMonth, List<String>>,
    val connectors: List<String>,
    val fillers: List<String>,
)

internal object RangesInMonthWordsByLocale {
    val RANGES_IN_MONTH_WORDS_BY_LOCALE: Map<LocaleKey, RangesInMonthWords> = mapOf(
        LocaleKey.ENGLISH to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("early", "beginning of", "start of"),
                RangeInMonth.MID to listOf("mid", "middle of"),
                RangeInMonth.LATE to listOf("late", "end of"),
            ),
            wordsMeaningWeek = listOf("week"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("first"),
                RangeInMonth.SECOND_WEEK to listOf("second"),
                RangeInMonth.THIRD_WEEK to listOf("third"),
                RangeInMonth.FOURTH_WEEK to listOf("fourth"),
                RangeInMonth.LAST_WEEK to listOf("last", "final"),
            ),
            connectors = listOf("to", "through", "thru"),
            fillers = listOf("of", "in"),
        ),
        LocaleKey.FRENCH to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("début"),
                RangeInMonth.MID to listOf("mi", "milieu"),
                RangeInMonth.LATE to listOf("fin"),
            ),
            wordsMeaningWeek = listOf("semaine"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("premiere"),
                RangeInMonth.SECOND_WEEK to listOf("deuxième"),
                RangeInMonth.THIRD_WEEK to listOf("troisième"),
                RangeInMonth.FOURTH_WEEK to listOf("quatrième"),
                RangeInMonth.LAST_WEEK to listOf("dernière"),
            ),
            connectors = listOf("à", "au"),
            fillers = listOf("de", "d", "du"),
        ),
        LocaleKey.GERMAN to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("Anfang"),
                RangeInMonth.MID to listOf("Mitte"),
                RangeInMonth.LATE to listOf("Ende"),
            ),
            wordsMeaningWeek = listOf("Woche"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("erste", "ersten"),
                RangeInMonth.SECOND_WEEK to listOf("zweite", "zweiten"),
                RangeInMonth.THIRD_WEEK to listOf("dritte", "dritten"),
                RangeInMonth.FOURTH_WEEK to listOf("vierte", "vierten"),
                RangeInMonth.LAST_WEEK to listOf("letzte", "letzten"),
            ),
            connectors = listOf("bis"),
            fillers = listOf("im", "vom", "von"),
        ),
        LocaleKey.ITALIAN to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("inizio", "primi"),
                RangeInMonth.MID to listOf("metà"),
                RangeInMonth.LATE to listOf("fine"),
            ),
            wordsMeaningWeek = listOf("settimana"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("prima"),
                RangeInMonth.SECOND_WEEK to listOf("seconda"),
                RangeInMonth.THIRD_WEEK to listOf("terza"),
                RangeInMonth.FOURTH_WEEK to listOf("quarta"),
                RangeInMonth.LAST_WEEK to listOf("ultima"),
            ),
            connectors = listOf("a"),
            fillers = listOf("di", "del", "dal"),
        ),
        LocaleKey.SPANISH to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("principios", "principio", "inicios", "inicio", "comienzos"),
                RangeInMonth.MID to listOf("mediados"),
                RangeInMonth.LATE to listOf("finales", "final", "fines"),
            ),
            wordsMeaningWeek = listOf("semana"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("primera"),
                RangeInMonth.SECOND_WEEK to listOf("segunda"),
                RangeInMonth.THIRD_WEEK to listOf("tercera"),
                RangeInMonth.FOURTH_WEEK to listOf("cuarta"),
                RangeInMonth.LAST_WEEK to listOf("última"),
            ),
            connectors = listOf("a"),
            fillers = listOf("de", "del"),
        ),
        LocaleKey.DUTCH to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("begin"),
                RangeInMonth.MID to listOf("midden", "medio"),
                RangeInMonth.LATE to listOf("eind", "einde"),
            ),
            wordsMeaningWeek = listOf("week"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("eerste"),
                RangeInMonth.SECOND_WEEK to listOf("tweede"),
                RangeInMonth.THIRD_WEEK to listOf("derde"),
                RangeInMonth.FOURTH_WEEK to listOf("vierde"),
                RangeInMonth.LAST_WEEK to listOf("laatste"),
            ),
            connectors = listOf("tot"),
            fillers = listOf("van"),
        ),
        LocaleKey.PORTUGUESE to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("início", "inícios", "começo"),
                RangeInMonth.MID to listOf("meados"),
                RangeInMonth.LATE to listOf("final", "finais", "fim"),
            ),
            wordsMeaningWeek = listOf("semana"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("primeira"),
                RangeInMonth.SECOND_WEEK to listOf("segunda"),
                RangeInMonth.THIRD_WEEK to listOf("terceira"),
                RangeInMonth.FOURTH_WEEK to listOf("quarta"),
                RangeInMonth.LAST_WEEK to listOf("última"),
            ),
            connectors = listOf("a"),
            fillers = listOf("de", "do", "da"),
        ),
        LocaleKey.SWEDISH to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("början"),
                RangeInMonth.MID to listOf("mitten"),
                RangeInMonth.LATE to listOf("slutet"),
            ),
            wordsMeaningWeek = listOf("veckan", "vecka"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("första"),
                RangeInMonth.SECOND_WEEK to listOf("andra"),
                RangeInMonth.THIRD_WEEK to listOf("tredje"),
                RangeInMonth.FOURTH_WEEK to listOf("fjärde"),
                RangeInMonth.LAST_WEEK to listOf("sista"),
            ),
            connectors = listOf("till"),
            fillers = listOf("av", "i", "från"),
        ),
        LocaleKey.DANISH to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("starten", "begyndelsen", "primo"),
                RangeInMonth.MID to listOf("midten", "medio"),
                RangeInMonth.LATE to listOf("slutningen", "udgangen", "ultimo"),
            ),
            wordsMeaningWeek = listOf("uge", "ugen"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("første"),
                RangeInMonth.SECOND_WEEK to listOf("anden"),
                RangeInMonth.THIRD_WEEK to listOf("tredje"),
                RangeInMonth.FOURTH_WEEK to listOf("fjerde"),
                RangeInMonth.LAST_WEEK to listOf("sidste"),
            ),
            connectors = listOf("til"),
            fillers = listOf("af", "i", "fra"),
        ),
        LocaleKey.POLISH to RangesInMonthWords(
            phrasesByRangeInMonth = mapOf(
                RangeInMonth.EARLY to listOf("początek", "początku"),
                RangeInMonth.MID to listOf("połowa", "połowie", "połowy"),
                RangeInMonth.LATE to listOf("koniec", "końca", "końcem"),
            ),
            wordsMeaningWeek = listOf("tydzień", "tygodniu"),
            weekOrdinalsByRangeInMonth = mapOf(
                RangeInMonth.FIRST_WEEK to listOf("pierwszy", "pierwszym"),
                RangeInMonth.SECOND_WEEK to listOf("drugi", "drugim"),
                RangeInMonth.THIRD_WEEK to listOf("trzeci", "trzecim"),
                RangeInMonth.FOURTH_WEEK to listOf("czwarty", "czwartym"),
                RangeInMonth.LAST_WEEK to listOf("ostatni", "ostatnim"),
            ),
            connectors = listOf("do"),
            fillers = listOf("od"),
        ),
    )
}
