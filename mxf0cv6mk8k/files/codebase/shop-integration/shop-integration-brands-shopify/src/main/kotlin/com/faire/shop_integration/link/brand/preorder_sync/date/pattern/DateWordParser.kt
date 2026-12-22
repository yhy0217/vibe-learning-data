package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderMonthNames
import java.time.Month

/** Parses one word as a piece of a date. Shared by every pattern. */
internal object DateWordParser {
    private const val YEARS_PER_CENTURY = 100
    private val TWO_DIGIT_YEAR = Regex("\\d{2}")
    private val DAY_WITH_OPTIONAL_ORDINAL = Regex("(\\d{1,2})(st|nd|rd|th|er|e|º|ª)?")
    private val PLAIN_NUMBER = Regex("\\d{1,2}")
    private val FOUR_DIGIT_YEAR = Regex("\\d{4}")
    private val FILLER_WORDS = setOf("de", "of")

    fun parseDay(word: String): Int? =
        DAY_WITH_OPTIONAL_ORDINAL.matchEntire(word)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 }

    fun parsePlainNumber(word: String): Int? = word.takeIf { PLAIN_NUMBER.matches(it) }?.toInt()

    fun parseMonthNumber(number: Int): Month? = number.takeIf { it in 1..12 }?.let { Month.of(it) }

    /** The month a word names in any supported language, with or without a year in the date. */
    fun parseMonthName(word: String): Month? = PreorderMonthNames.monthOf(word)

    fun parseYear(word: String, acceptedYears: IntRange): Int? =
        word.takeIf { FOUR_DIGIT_YEAR.matches(it) }?.toInt()?.takeIf { it in acceptedYears }

    fun parseTwoDigitYear(word: String, acceptedYears: IntRange): Int? {
        val lastTwoDigits = word.takeIf { TWO_DIGIT_YEAR.matches(it) }?.toInt() ?: return null
        return acceptedYears.firstOrNull { it % YEARS_PER_CENTURY == lastTwoDigits }
    }

    fun isFourDigitNumber(word: String?): Boolean = word != null && FOUR_DIGIT_YEAR.matches(word)

    fun isFiller(word: String?): Boolean = word != null && word in FILLER_WORDS
}
