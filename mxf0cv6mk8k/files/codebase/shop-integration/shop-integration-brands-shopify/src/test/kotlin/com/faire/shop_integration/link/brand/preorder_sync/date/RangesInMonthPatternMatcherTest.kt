package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternContext
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatch
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.RangesInMonthPatternMatcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private val EARLY_MARCH_2027 = daysOf(2027, 3, 1, 10)
private val MID_MARCH_2027 = daysOf(2027, 3, 11, 20)
private val LATE_APRIL_2027 = daysOf(2027, 4, 21, 30)
private val SECOND_WEEK_OF_MAY_2027 = daysOf(2027, 5, 8, 14)

@TagProductArea(ProductArea.PREORDERS)
internal class RangesInMonthPatternMatcherTest {
    @ParameterizedTest
    @MethodSource("rangesInMonth")
    fun `reads a part of a month as the days of that part`(text: String, expectedMatch: DatePatternMatch) {
        assertThat(RangesInMonthPatternMatcher.matchAt(PreorderTextNormalizer.words(text), 0, contextOf()))
            .isEqualTo(expectedMatch)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "end of July 2025",
            "mid March 5",
            "late to early March",
            "mid to 2nd week of March",
            "early spring",
            "mid March 2099",
        ],
    )
    fun `does not read text that is not a part of a month`(text: String) {
        val words = PreorderTextNormalizer.words(text)

        assertThat(RangesInMonthPatternMatcher.matchAt(words, 0, contextOf())).isNull()
    }

    companion object {
        @JvmStatic
        fun rangesInMonth(): List<Arguments> {
            return listOf(
                Arguments.of("early March", foundWithoutYear(2, EARLY_MARCH_2027)),
                Arguments.of("early August", foundWithoutYear(2, daysOf(2027, 8, 1, 10))),
                Arguments.of("mid-March 2027", found(3, MID_MARCH_2027)),
                Arguments.of("Mid March, 2027", found(3, MID_MARCH_2027)),
                Arguments.of("end of April", foundWithoutYear(3, LATE_APRIL_2027)),
                Arguments.of("late February 2028", found(3, daysOf(2028, 2, 21, 29))),
                Arguments.of("late February", foundWithoutYear(2, daysOf(2027, 2, 21, 28))),
                Arguments.of("2nd week of May", foundWithoutYear(4, SECOND_WEEK_OF_MAY_2027)),
                Arguments.of("first week of March", foundWithoutYear(4, daysOf(2027, 3, 1, 7))),
                Arguments.of("3rd week of March", foundWithoutYear(4, daysOf(2027, 3, 15, 21))),
                Arguments.of("4th week of March", foundWithoutYear(4, daysOf(2027, 3, 22, 28))),
                Arguments.of("last week of March", foundWithoutYear(4, daysOf(2027, 3, 25, 31))),
                Arguments.of("mid to late March", foundWithoutYear(4, daysOf(2027, 3, 11, 31))),
                Arguments.of("early-mid March", foundWithoutYear(3, daysOf(2027, 3, 1, 20))),
                Arguments.of("Mitte März 2027", found(3, MID_MARCH_2027)),
                Arguments.of("mediados de marzo de 2027", found(5, MID_MARCH_2027)),
            )
        }

        private fun contextOf(): DatePatternContext {
            return DatePatternContext(
                today = MID_JANUARY_2027,
                acceptedYears = MID_JANUARY_2027.year - 1..MID_JANUARY_2027.year + 10,
                numericDateOrder = NumericDateOrder.MONTH_FIRST,
            )
        }

        private fun found(matchedWordCount: Int, interval: DateInterval): DatePatternMatch =
            DatePatternMatch(
                matchedWordCount = matchedWordCount,
                interval = interval,
                patternName = PreorderDatePatternName.RANGES_IN_MONTH,
            )

        private fun foundWithoutYear(matchedWordCount: Int, interval: DateInterval): DatePatternMatch =
            DatePatternMatch(
                matchedWordCount = matchedWordCount,
                interval = interval,
                patternName = PreorderDatePatternName.RANGES_IN_MONTH,
                isYearInferred = true,
            )
    }
}

private fun daysOf(year: Int, month: Int, firstDay: Int, lastDay: Int): DateInterval =
    DateInterval(start = LocalDate.of(year, month, firstDay), end = LocalDate.of(year, month, lastDay))
