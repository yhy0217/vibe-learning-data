package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternContext
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternIssue
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DateRangePatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DayMonthWithoutYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DayMonthYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.MonthDayWithoutYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.MonthDayYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.MonthWithoutYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.MonthYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.NumericDayMonthTwoDigitYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.NumericDayMonthYearPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.RangesInMonthPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.WeekOfDayPatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.YearMonthDayPatternMatcher
import java.time.LocalDate

/**
 * [precedingWords] are the words just before the date, in order, at most the cap the caller asked for. [interval] is
 * null when the words look like a date but are not one, and [issue] says why.
 */
internal data class PreorderTextDateCandidate(
    val precedingWords: List<String>,
    val interval: DateInterval?,
    val patternName: PreorderDatePatternName,
    val issue: DatePatternIssue? = null,
)

/** Finds date-like word sequences in product text, whatever words come before them. */
internal object PreorderTextDateCandidateFinder {
    private const val ACCEPTED_YEARS_BEFORE_TODAY = 1
    private const val ACCEPTED_YEARS_AFTER_TODAY = 10

    /**
     * Longest patterns first, so "march 1 2027" is one day and never "march 1" plus a stray year, and "march 1" is a
     * day and never "march" plus a stray number. Parts of a month come first so "early march 2027" is never read as
     * the whole month.
     */
    private val DATE_PATTERNS: List<DatePatternMatcher> = listOf(
        DateRangePatternMatcher,
        RangesInMonthPatternMatcher,
        WeekOfDayPatternMatcher,
        DayMonthYearPatternMatcher,
        MonthDayYearPatternMatcher,
        YearMonthDayPatternMatcher,
        MonthYearPatternMatcher,
        NumericDayMonthYearPatternMatcher,
        NumericDayMonthTwoDigitYearPatternMatcher,
        MonthDayWithoutYearPatternMatcher,
        DayMonthWithoutYearPatternMatcher,
        MonthWithoutYearPatternMatcher,
    )

    /**
     * [today] bounds the years that read as dates and places dates with no year. [numericDateOrder] decides dates such
     * as 03/04/2027 that are valid days in both orders. Each candidate carries at most [maxPrecedingWordsToCapture]
     * words of context before it; the caller knows how much it needs.
     */
    fun find(
        words: List<String>,
        today: LocalDate,
        numericDateOrder: NumericDateOrder,
        maxPrecedingWordsToCapture: Int,
    ): List<PreorderTextDateCandidate> {
        val context = DatePatternContext(
            today = today,
            acceptedYears = (today.year - ACCEPTED_YEARS_BEFORE_TODAY)..(today.year + ACCEPTED_YEARS_AFTER_TODAY),
            numericDateOrder = numericDateOrder,
        )
        val candidates = mutableListOf<PreorderTextDateCandidate>()
        var index = 0
        while (index < words.size) {
            val match = DATE_PATTERNS.firstNotNullOfOrNull { pattern -> pattern.matchAt(words, index, context) }
            if (match == null) {
                index++
            } else {
                candidates += PreorderTextDateCandidate(
                    precedingWords = words.subList(maxOf(0, index - maxPrecedingWordsToCapture), index),
                    interval = match.interval,
                    patternName = match.patternName,
                    issue = match.issue,
                )
                index += match.matchedWordCount
            }
        }
        return candidates
    }
}
