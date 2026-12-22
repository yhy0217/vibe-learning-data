package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternContext
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternIssue
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatch
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DateRangePatternMatcher
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate

private val DECEMBER_3_2026 = LocalDate.of(2026, 12, 3)

@TagProductArea(ProductArea.PREORDERS)
internal class DateRangePatternMatcherTest {
    @ParameterizedTest
    @MethodSource("rangePhrases")
    fun `reads two dates around the words of a range phrase, counting from the phrase's first word`(
        text: String,
        expectedMatch: DatePatternMatch,
    ) {
        assertThat(match(text)).isEqualTo(expectedMatch)
    }

    @ParameterizedTest
    @MethodSource("rangesOfEachBoundaryDatePattern")
    fun `reads both dates of a range with each boundary date pattern`(
        text: String,
        numericDateOrder: NumericDateOrder,
        expectedMatch: DatePatternMatch,
    ) {
        assertThat(match(text = text, numericDateOrder = numericDateOrder)).isEqualTo(expectedMatch)
    }

    @Test
    fun `places a date with no year relative to the other end of the range`() {
        assertThat(match("Nov 2027 to Feb")).isEqualTo(
            rangeWithYearOf(matchedWordCount = 4, start = dayOf(2027, 11, 1), end = dayOf(2028, 2, 29)),
        )
    }

    @Test
    fun `reports a range that ends before it starts`() {
        assertThat(match("April 2027 - March 2027")).isEqualTo(
            DatePatternMatch(
                matchedWordCount = 4,
                interval = null,
                patternName = PreorderDatePatternName.DATE_RANGE,
                issue = DatePatternIssue.RANGE_END_BEFORE_START,
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "March 2027 or April 2027",
            "between March April",
            "March 2027",
            "March to",
            "March 1-15",
            "1/15/27 - 2/15/27",
        ],
    )
    fun `reads no range when the words around the dates are not a range phrase with two dates it can read`(
        text: String,
    ) {
        assertThat(match(text)).isNull()
    }

    private fun match(
        text: String,
        numericDateOrder: NumericDateOrder = NumericDateOrder.MONTH_FIRST,
    ): DatePatternMatch? {
        val context = DatePatternContext(
            today = DECEMBER_3_2026,
            acceptedYears = DECEMBER_3_2026.year - 1..DECEMBER_3_2026.year + 10,
            numericDateOrder = numericDateOrder,
        )
        return DateRangePatternMatcher.matchAt(PreorderTextNormalizer.words(text), 0, context)
    }

    companion object {
        @JvmStatic
        fun rangePhrases(): List<Arguments> = listOf(
            Arguments.of(
                "March to April",
                rangeWithNoYearOf(matchedWordCount = 3, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 30)),
            ),
            Arguments.of(
                "between March and April",
                rangeWithNoYearOf(matchedWordCount = 4, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 30)),
            ),
            Arguments.of(
                "maart tot en met april",
                rangeWithNoYearOf(matchedWordCount = 5, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 30)),
            ),
            Arguments.of(
                "March - April",
                rangeWithNoYearOf(matchedWordCount = 2, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 30)),
            ),
        )

        @JvmStatic
        fun rangesOfEachBoundaryDatePattern(): List<Arguments> = listOf(
            Arguments.of(
                "late April to early May",
                NumericDateOrder.MONTH_FIRST,
                rangeWithNoYearOf(matchedWordCount = 5, start = dayOf(2027, 4, 21), end = dayOf(2027, 5, 10)),
            ),
            Arguments.of(
                "Mar 1 - Apr 15",
                NumericDateOrder.MONTH_FIRST,
                rangeWithNoYearOf(matchedWordCount = 4, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 15)),
            ),
            Arguments.of(
                "1er mars au 15 avril",
                NumericDateOrder.MONTH_FIRST,
                rangeWithNoYearOf(matchedWordCount = 5, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 15)),
            ),
            Arguments.of(
                "1 March 2027 - 15 April 2027",
                NumericDateOrder.MONTH_FIRST,
                rangeWithYearOf(matchedWordCount = 6, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 15)),
            ),
            Arguments.of(
                "March 1 2027 to April 15 2027",
                NumericDateOrder.MONTH_FIRST,
                rangeWithYearOf(matchedWordCount = 7, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 15)),
            ),
            Arguments.of(
                "2027-03-01 - 2027-04-15",
                NumericDateOrder.MONTH_FIRST,
                rangeWithYearOf(matchedWordCount = 6, start = dayOf(2027, 3, 1), end = dayOf(2027, 4, 15)),
            ),
            Arguments.of(
                "Dec 2026 - Jan 2027",
                NumericDateOrder.MONTH_FIRST,
                rangeWithYearOf(matchedWordCount = 4, start = dayOf(2026, 12, 1), end = dayOf(2027, 1, 31)),
            ),
            Arguments.of(
                "03/01/2027 - 03/15/2027",
                NumericDateOrder.MONTH_FIRST,
                rangeWithYearOf(matchedWordCount = 6, start = dayOf(2027, 3, 1), end = dayOf(2027, 3, 15)),
            ),
        )

        private fun rangeWithNoYearOf(matchedWordCount: Int, start: LocalDate, end: LocalDate): DatePatternMatch =
            DatePatternMatch(
                matchedWordCount = matchedWordCount,
                interval = DateInterval(start = start, end = end),
                patternName = PreorderDatePatternName.DATE_RANGE,
                isYearInferred = true,
            )

        private fun rangeWithYearOf(matchedWordCount: Int, start: LocalDate, end: LocalDate): DatePatternMatch =
            DatePatternMatch(
                matchedWordCount = matchedWordCount,
                interval = DateInterval(start = start, end = end),
                patternName = PreorderDatePatternName.DATE_RANGE,
            )

        private fun dayOf(year: Int, month: Int, day: Int): LocalDate = LocalDate.of(year, month, day)
    }
}
