package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternIssue
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatch
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatchCombiner
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.LocalDate
import java.time.YearMonth

private const val MATCHED_WORD_COUNT = 5
private val BOUNDARY_PATTERN_NAME = PreorderDatePatternName.MONTH_YEAR

@TagProductArea(ProductArea.PREORDERS)
internal class DatePatternMatchCombinerTest {
    @ParameterizedTest
    @MethodSource("combinedRanges")
    fun `combines two dates into one range, placing any year that was inferred`(
        startDateMatch: DatePatternMatch,
        endDateMatch: DatePatternMatch,
        expectedRange: DateInterval,
        isYearInferred: Boolean,
    ) {
        assertThat(combine(startDateMatch, endDateMatch)).isEqualTo(
            DatePatternMatch(
                matchedWordCount = MATCHED_WORD_COUNT,
                interval = expectedRange,
                patternName = PreorderDatePatternName.DATE_RANGE,
                isYearInferred = isYearInferred,
            ),
        )
    }

    @ParameterizedTest
    @MethodSource("rangesEndingBeforeTheyStart")
    fun `reports a range whose end comes before its start`(
        startDateMatch: DatePatternMatch,
        endDateMatch: DatePatternMatch,
    ) {
        assertThat(combine(startDateMatch, endDateMatch)).isEqualTo(
            DatePatternMatch(
                matchedWordCount = MATCHED_WORD_COUNT,
                interval = null,
                patternName = PreorderDatePatternName.DATE_RANGE,
                issue = DatePatternIssue.RANGE_END_BEFORE_START,
            ),
        )
    }

    @ParameterizedTest
    @MethodSource("rangesWithAMovedDayThatDoesNotExist")
    fun `combines nothing when a day moved into the other end's year does not exist`(
        startDateMatch: DatePatternMatch,
        endDateMatch: DatePatternMatch,
    ) {
        assertThat(combine(startDateMatch, endDateMatch)).isNull()
    }

    @Test
    fun `combines nothing when either date has no interval`() {
        val dateWithNoInterval = DatePatternMatch(matchedWordCount = 1, interval = null, patternName = BOUNDARY_PATTERN_NAME)
        val dateWithAnInterval = writtenYear(monthOf(2027, 3))

        assertThat(combine(dateWithNoInterval, dateWithAnInterval)).isNull()
        assertThat(combine(dateWithAnInterval, dateWithNoInterval)).isNull()
    }

    private fun combine(startDateMatch: DatePatternMatch, endDateMatch: DatePatternMatch): DatePatternMatch? =
        DatePatternMatchCombiner.combineIntoDateRange(
            startDateMatch = startDateMatch,
            endDateMatch = endDateMatch,
            matchedWordCount = MATCHED_WORD_COUNT,
        )

    companion object {
        @JvmStatic
        fun combinedRanges(): List<Arguments> = listOf(
            Arguments.of(
                writtenYear(monthOf(2026, 12)),
                writtenYear(monthOf(2027, 1)),
                rangeOf(start = LocalDate.of(2026, 12, 1), end = LocalDate.of(2027, 1, 31)),
                false,
            ),
            Arguments.of(
                inferredYear(monthOf(2027, 3)),
                inferredYear(monthOf(2027, 4)),
                rangeOf(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 4, 30)),
                true,
            ),
            Arguments.of(
                inferredYear(dayOf(2026, 12, 20)),
                inferredYear(dayOf(2026, 1, 5)),
                rangeOf(start = LocalDate.of(2026, 12, 20), end = LocalDate.of(2027, 1, 5)),
                true,
            ),
            Arguments.of(
                writtenYear(monthOf(2027, 11)),
                inferredYear(monthOf(2026, 12)),
                rangeOf(start = LocalDate.of(2027, 11, 1), end = LocalDate.of(2027, 12, 31)),
                false,
            ),
            Arguments.of(
                writtenYear(monthOf(2027, 11)),
                inferredYear(monthOf(2027, 2)),
                rangeOf(start = LocalDate.of(2027, 11, 1), end = LocalDate.of(2028, 2, 29)),
                false,
            ),
            Arguments.of(
                inferredYear(monthOf(2026, 3)),
                writtenYear(monthOf(2028, 4)),
                rangeOf(start = LocalDate.of(2028, 3, 1), end = LocalDate.of(2028, 4, 30)),
                false,
            ),
            Arguments.of(
                inferredYear(monthOf(2030, 11)),
                writtenYear(monthOf(2028, 1)),
                rangeOf(start = LocalDate.of(2027, 11, 1), end = LocalDate.of(2028, 1, 31)),
                false,
            ),
        )

        @JvmStatic
        fun rangesEndingBeforeTheyStart(): List<Arguments> = listOf(
            Arguments.of(writtenYear(monthOf(2027, 4)), writtenYear(monthOf(2027, 3))),
            Arguments.of(inferredYear(dayOf(2027, 3, 15)), inferredYear(dayOf(2027, 3, 1))),
        )

        @JvmStatic
        fun rangesWithAMovedDayThatDoesNotExist(): List<Arguments> = listOf(
            Arguments.of(inferredYear(dayOf(2028, 2, 29)), writtenYear(dayOf(2027, 3, 5))),
            Arguments.of(writtenYear(monthOf(2028, 11)), inferredYear(dayOf(2028, 2, 29))),
        )

        private fun writtenYear(interval: DateInterval): DatePatternMatch =
            DatePatternMatch(matchedWordCount = 1, interval = interval, patternName = BOUNDARY_PATTERN_NAME)

        private fun inferredYear(interval: DateInterval): DatePatternMatch = DatePatternMatch(
            matchedWordCount = 1,
            interval = interval,
            patternName = BOUNDARY_PATTERN_NAME,
            isYearInferred = true,
        )

        private fun monthOf(year: Int, month: Int): DateInterval = DateInterval.ofMonth(YearMonth.of(year, month))

        private fun dayOf(year: Int, month: Int, day: Int): DateInterval =
            DateInterval.ofDay(LocalDate.of(year, month, day))

        private fun rangeOf(start: LocalDate, end: LocalDate): DateInterval = DateInterval(start = start, end = end)
    }
}
