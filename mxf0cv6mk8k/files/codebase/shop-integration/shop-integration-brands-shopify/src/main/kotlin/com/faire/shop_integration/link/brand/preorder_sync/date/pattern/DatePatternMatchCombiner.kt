package com.faire.shop_integration.link.brand.preorder_sync.date.pattern

import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import java.time.LocalDate
import java.time.YearMonth

/**
 * Combines the matches of a start date and an end date into one match spanning both. A date with no explicit year
 * takes the year of the other end, rolled forward or back a year when its month would otherwise put the end before the
 * start. When neither end has an explicit year, the start keeps its own year and the end follows it.
 */
internal object DatePatternMatchCombiner {
    /**
     * One match covering [matchedWordCount] words, from the start of [startDateMatch] to the end of [endDateMatch],
     * or a match with [DatePatternIssue.RANGE_END_BEFORE_START] when the end comes before the start. Null when either
     * match has no interval, or a day of either does not exist in the year it is placed in.
     */
    fun combineIntoDateRange(
        startDateMatch: DatePatternMatch,
        endDateMatch: DatePatternMatch,
        matchedWordCount: Int,
    ): DatePatternMatch? {
        val startDateInterval = startDateMatch.interval ?: return null
        val endDateInterval = endDateMatch.interval ?: return null

        val isOnlyStartYearInferred = startDateMatch.isYearInferred && !endDateMatch.isYearInferred
        val (startDateWithResolvedYear, endDateWithResolvedYear) = when {
            isOnlyStartYearInferred -> startDateInterval.withYearOnOrBefore(endDateInterval)
                ?.let { movedStartDate -> movedStartDate to endDateInterval }
            endDateMatch.isYearInferred -> endDateInterval.withYearOnOrAfter(startDateInterval)
                ?.let { movedEndDate -> startDateInterval to movedEndDate }
            else -> startDateInterval to endDateInterval
        } ?: return null

        if (endDateWithResolvedYear.end.isBefore(startDateWithResolvedYear.start)) {
            return DatePatternMatch(
                matchedWordCount = matchedWordCount,
                interval = null,
                patternName = PreorderDatePatternName.DATE_RANGE,
                issue = DatePatternIssue.RANGE_END_BEFORE_START,
            )
        }

        return DatePatternMatch(
            matchedWordCount = matchedWordCount,
            interval = DateInterval(start = startDateWithResolvedYear.start, end = endDateWithResolvedYear.end),
            patternName = PreorderDatePatternName.DATE_RANGE,
            isYearInferred = startDateMatch.isYearInferred && endDateMatch.isYearInferred,
        )
    }

    private fun DateInterval.withYearOnOrAfter(anchor: DateInterval): DateInterval? {
        val year = if (start.month < anchor.start.month) anchor.start.year + 1 else anchor.start.year
        return withYear(year)
    }

    private fun DateInterval.withYearOnOrBefore(anchor: DateInterval): DateInterval? {
        val year = if (end.month > anchor.end.month) anchor.end.year - 1 else anchor.end.year
        return withYear(year)
    }

    private fun DateInterval.withYear(year: Int): DateInterval? {
        val startMonth = YearMonth.from(start)
        if (this == DateInterval.ofMonth(startMonth)) return DateInterval.ofMonth(startMonth.withYear(year))
        val movedStart = start.withYearOrNull(year) ?: return null
        val movedEnd = end.withYearOrNull(year + end.year - start.year) ?: return null
        return DateInterval(start = movedStart, end = movedEnd)
    }

    private fun LocalDate.withYearOrNull(year: Int): LocalDate? =
        YearMonth.of(year, month).takeIf { it.isValidDay(dayOfMonth) }?.atDay(dayOfMonth)
}
