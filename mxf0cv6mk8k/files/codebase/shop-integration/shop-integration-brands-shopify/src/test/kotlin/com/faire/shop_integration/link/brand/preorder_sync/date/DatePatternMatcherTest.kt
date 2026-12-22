package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternContext
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatch
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatcher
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
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private val MARCH_1_2027 = DateInterval.ofDay(LocalDate.of(2027, 3, 1))
private val APRIL_3_2027 = DateInterval.ofDay(LocalDate.of(2027, 4, 3))
private val ALL_MATCHERS = listOf(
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

@TagProductArea(ProductArea.PREORDERS)
internal class DatePatternMatcherTest {
    @ParameterizedTest
    @MethodSource("datesWithAnInterval")
    fun `reads the interval of each date pattern`(
        matcher: DatePatternMatcher,
        text: String,
        context: DatePatternContext,
        expectedMatch: DatePatternMatch,
    ) {
        assertThat(matchStartingAtFirstWord(matcher, text, context)).isEqualTo(expectedMatch)
    }

    @ParameterizedTest
    @MethodSource("notCandidates")
    fun `no pattern reads text that is not a date candidate`(text: String, numericDateOrder: NumericDateOrder) {
        val words = PreorderTextNormalizer.words(text)
        val context = contextOf(numericDateOrder = numericDateOrder)

        assertThat(ALL_MATCHERS).allSatisfy { matcher ->
            assertThat(matcher.matchAt(words, 0, context)).isNull()
        }
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            25/04/2027, MONTH_FIRST
            04/25/2027, DAY_FIRST""",
    )
    fun `does not read a numeric date that is not a valid day in the numeric date order`(
        text: String,
        numericDateOrder: NumericDateOrder,
    ) {
        val match = matchStartingAtFirstWord(
            matcher = NumericDayMonthYearPatternMatcher,
            text = text,
            context = contextOf(numericDateOrder = numericDateOrder),
        )

        assertThat(match).isNull()
    }

    @Test
    fun `does not read a two-digit year numeric date that is not a valid day in day-first order`() {
        val match = matchStartingAtFirstWord(
            matcher = NumericDayMonthTwoDigitYearPatternMatcher,
            text = "1/20/26",
            context = contextOf(numericDateOrder = NumericDateOrder.DAY_FIRST),
        )

        assertThat(match).isNull()
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            30 feb,          1
            30 de febrero,   2
            March 1 2019,    0
            March 2019,      0
            March de 2099,   0
            feb 29,          0""",
    )
    fun `does not read a month name next to a day or a four-digit number as a whole month`(text: String, index: Int) {
        val words = PreorderTextNormalizer.words(text)

        assertThat(MonthWithoutYearPatternMatcher.matchAt(words, index, contextOf())).isNull()
    }

    @Test
    fun `does not read a day followed by may and a verb as a day in May`() {
        assertThat(
            DayMonthWithoutYearPatternMatcher.matchAt(PreorderTextNormalizer.words("10 may take"), 0, contextOf()),
        ).isNull()
    }

    @Test
    fun `does not read may followed by a verb as the month`() {
        assertThat(MonthWithoutYearPatternMatcher.matchAt(PreorderTextNormalizer.words("may take"), 0, contextOf()))
            .isNull()
    }

    private fun matchStartingAtFirstWord(
        matcher: DatePatternMatcher,
        text: String,
        context: DatePatternContext,
    ): DatePatternMatch? {
        return matcher.matchAt(PreorderTextNormalizer.words(text), 0, context)
    }

    companion object {
        @JvmStatic
        fun datesWithAnInterval(): List<Arguments> {
            val dayMonthYearExamples = listOf(
                "1. März 2027" to 3,
                "1 de marzo de 2027" to 5,
                "1st of march 2027" to 4,
                "1er mars 2027" to 3,
                "1 marca 2027" to 3,
                "1 maart 2027" to 3,
                "1 marts 2027" to 3,
                "1 de março de 2027" to 5,
                "1 marzo 2027" to 3,
                "1 mars 2027" to 3,
            ).map { (text, wordCount) ->
                Arguments.of(DayMonthYearPatternMatcher, text, contextOf(), found(PreorderDatePatternName.DAY_MONTH_YEAR, wordCount, MARCH_1_2027))
            }
            return dayMonthYearExamples + listOf(
                Arguments.of(
                    NumericDayMonthTwoDigitYearPatternMatcher,
                    "1/20/26",
                    contextOf(numericDateOrder = NumericDateOrder.MONTH_FIRST),
                    found(PreorderDatePatternName.NUMERIC_DAY_MONTH_TWO_DIGIT_YEAR, 3, DateInterval.ofDay(LocalDate.of(2026, 1, 20))),
                ),
                Arguments.of(MonthDayYearPatternMatcher, "March 1, 2027", contextOf(), found(PreorderDatePatternName.MONTH_DAY_YEAR, 3, MARCH_1_2027)),
                Arguments.of(MonthDayYearPatternMatcher, "march 1st 2027", contextOf(), found(PreorderDatePatternName.MONTH_DAY_YEAR, 3, MARCH_1_2027)),
                Arguments.of(YearMonthDayPatternMatcher, "2027-03-01", contextOf(), found(PreorderDatePatternName.YEAR_MONTH_DAY, 3, MARCH_1_2027)),
                Arguments.of(MonthYearPatternMatcher, "March 2027", contextOf(), found(PreorderDatePatternName.MONTH_YEAR, 2, monthOf(2027, Month.MARCH))),
                Arguments.of(MonthYearPatternMatcher, "mar 2027", contextOf(), found(PreorderDatePatternName.MONTH_YEAR, 2, monthOf(2027, Month.MARCH))),
                Arguments.of(
                    MonthYearPatternMatcher,
                    "marzo de 2027",
                    contextOf(),
                    found(PreorderDatePatternName.MONTH_YEAR, 3, monthOf(2027, Month.MARCH)),
                ),
                Arguments.of(
                    MonthYearPatternMatcher,
                    "February 2028",
                    contextOf(),
                    found(PreorderDatePatternName.MONTH_YEAR, 2, monthOf(2028, Month.FEBRUARY)),
                ),
                Arguments.of(MonthYearPatternMatcher, "March 2026", contextOf(), found(PreorderDatePatternName.MONTH_YEAR, 2, monthOf(2026, Month.MARCH))),
                Arguments.of(MonthYearPatternMatcher, "March 2037", contextOf(), found(PreorderDatePatternName.MONTH_YEAR, 2, monthOf(2037, Month.MARCH))),
                Arguments.of(
                    NumericDayMonthYearPatternMatcher,
                    "03/04/2027",
                    contextOf(numericDateOrder = NumericDateOrder.DAY_FIRST),
                    found(PreorderDatePatternName.NUMERIC_DAY_MONTH_YEAR, 3, APRIL_3_2027),
                ),
                Arguments.of(
                    NumericDayMonthYearPatternMatcher,
                    "03/04/2027",
                    contextOf(numericDateOrder = NumericDateOrder.MONTH_FIRST),
                    found(PreorderDatePatternName.NUMERIC_DAY_MONTH_YEAR, 3, DateInterval.ofDay(LocalDate.of(2027, 3, 4))),
                ),
                Arguments.of(
                    NumericDayMonthYearPatternMatcher,
                    "03.04.2027",
                    contextOf(numericDateOrder = NumericDateOrder.DAY_FIRST),
                    found(PreorderDatePatternName.NUMERIC_DAY_MONTH_YEAR, 3, APRIL_3_2027),
                ),
                Arguments.of(
                    NumericDayMonthYearPatternMatcher,
                    "03-04-2027",
                    contextOf(numericDateOrder = NumericDateOrder.DAY_FIRST),
                    found(PreorderDatePatternName.NUMERIC_DAY_MONTH_YEAR, 3, APRIL_3_2027),
                ),
                Arguments.of(
                    MonthDayWithoutYearPatternMatcher,
                    "May 5",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR, 2, dayOf(2027, 5, 5)),
                ),
                Arguments.of(
                    MonthDayWithoutYearPatternMatcher,
                    "Jan 15",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR, 2, dayOf(2027, 1, 15)),
                ),
                Arguments.of(
                    MonthDayWithoutYearPatternMatcher,
                    "Dec 31",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR, 2, dayOf(2026, 12, 31)),
                ),
                Arguments.of(
                    MonthDayWithoutYearPatternMatcher,
                    "Jul 15",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR, 2, dayOf(2027, 7, 15)),
                ),
                Arguments.of(
                    MonthDayWithoutYearPatternMatcher,
                    "Jan 1",
                    contextOf(today = LocalDate.of(2027, 12, 15)),
                    foundWithoutYear(PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR, 2, dayOf(2028, 1, 1)),
                ),
                Arguments.of(
                    MonthDayWithoutYearPatternMatcher,
                    "Feb 29",
                    contextOf(today = LocalDate.of(2027, 12, 15)),
                    foundWithoutYear(PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR, 2, dayOf(2028, 2, 29)),
                ),
                Arguments.of(
                    DayMonthWithoutYearPatternMatcher,
                    "5 May",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.DAY_MONTH_WITHOUT_YEAR, 2, dayOf(2027, 5, 5)),
                ),
                Arguments.of(
                    DayMonthWithoutYearPatternMatcher,
                    "5 de mayo",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.DAY_MONTH_WITHOUT_YEAR, 3, dayOf(2027, 5, 5)),
                ),
                Arguments.of(
                    DayMonthWithoutYearPatternMatcher,
                    "1er mai",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.DAY_MONTH_WITHOUT_YEAR, 2, dayOf(2027, 5, 1)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "March",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.MARCH)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "March Birthstone",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.MARCH)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "März Versand",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.MARCH)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "January",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.JANUARY)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "may",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.MAY)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "May order",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.MAY)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "march order",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.MARCH)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "March 50",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.MARCH)),
                ),
                Arguments.of(
                    MonthWithoutYearPatternMatcher,
                    "August",
                    contextOf(),
                    foundWithoutYear(PreorderDatePatternName.MONTH_WITHOUT_YEAR, 1, monthOf(2027, Month.AUGUST)),
                ),
            )
        }

        @JvmStatic
        fun notCandidates(): List<Arguments> {
            val texts = listOf(
                "fall 2026",
                "q1 2027",
                "6 weeks",
                "feb 30 2027",
                "2027 13 01",
                "31/04/2027",
                "04/31/2027",
                "13/13/2027",
                "30/02/2027",
                "10/12/14",
                "feb 29",
                "March 2019",
                "March 2099",
                "March 2025",
                "March 2038",
                "March 1 2019",
                "March 1 2099",
                "1 march 2019",
                "1 de marzo de 2099",
            )
            return NumericDateOrder.entries.flatMap { order -> texts.map { text -> Arguments.of(text, order) } }
        }

        private fun contextOf(
            today: LocalDate = MID_JANUARY_2027,
            numericDateOrder: NumericDateOrder = NumericDateOrder.MONTH_FIRST,
        ): DatePatternContext {
            return DatePatternContext(
                today = today,
                acceptedYears = today.year - 1..today.year + 10,
                numericDateOrder = numericDateOrder,
            )
        }

        private fun found(
            patternName: PreorderDatePatternName,
            matchedWordCount: Int,
            interval: DateInterval,
        ): DatePatternMatch =
            DatePatternMatch(matchedWordCount = matchedWordCount, interval = interval, patternName = patternName)

        private fun foundWithoutYear(
            patternName: PreorderDatePatternName,
            matchedWordCount: Int,
            interval: DateInterval,
        ): DatePatternMatch = DatePatternMatch(
            matchedWordCount = matchedWordCount,
            interval = interval,
            patternName = patternName,
            isYearInferred = true,
        )

        private fun dayOf(year: Int, month: Int, day: Int): DateInterval =
            DateInterval.ofDay(LocalDate.of(year, month, day))

        private fun monthOf(year: Int, month: Month): DateInterval =
            DateInterval.ofMonth(YearMonth.of(year, month))
    }
}
