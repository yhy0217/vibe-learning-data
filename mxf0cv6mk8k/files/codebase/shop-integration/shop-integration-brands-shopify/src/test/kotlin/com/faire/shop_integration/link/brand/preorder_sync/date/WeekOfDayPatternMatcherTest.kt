package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternContext
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DatePatternMatch
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.WeekOfDayPatternMatcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private val WEEK_OF_MAY_12_2027 = DateInterval(start = LocalDate.of(2027, 5, 12), end = LocalDate.of(2027, 5, 18))

@TagProductArea(ProductArea.PREORDERS)
internal class WeekOfDayPatternMatcherTest {
    @ParameterizedTest
    @MethodSource("weeksOfADayInEveryLanguage")
    fun `reads week of a day in every supported language`(text: String, matchedWordCount: Int) {
        assertThat(matchAtStart(text)).isEqualTo(foundWithoutYear(matchedWordCount, WEEK_OF_MAY_12_2027))
    }

    @ParameterizedTest
    @MethodSource("weeksOfADay")
    fun `reads week of a day as the seven days starting that day`(text: String, expectedMatch: DatePatternMatch) {
        assertThat(matchAtStart(text)).isEqualTo(expectedMatch)
    }

    @Test
    fun `reads week of a day that comes after the first word`() {
        val words = PreorderTextNormalizer.words("Ships week of May 12")

        assertThat(WeekOfDayPatternMatcher.matchAt(words, 1, contextOf()))
            .isEqualTo(foundWithoutYear(4, WEEK_OF_MAY_12_2027))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "week May 12",
            "of May 12",
            "month of May 12",
            "Monday of May 12",
            "week in May 12",
            "week of March",
            "week of spring",
            "week",
            "",
        ],
    )
    fun `does not read text that is not week of a day`(text: String) {
        assertThat(matchAtStart(text)).isNull()
    }

    companion object {
        @JvmStatic
        fun weeksOfADayInEveryLanguage(): List<Arguments> {
            return listOf(
                Arguments.of("week of May 12", 4),
                Arguments.of("semaine du 12 mai", 4),
                Arguments.of("Woche vom 12. Mai", 4),
                Arguments.of("settimana del 12 maggio", 4),
                Arguments.of("semana del 12 de mayo", 5),
                Arguments.of("week van 12 mei", 4),
                Arguments.of("semana de 12 de maio", 5),
                Arguments.of("veckan från 12 maj", 4),
                Arguments.of("ugen fra 12 maj", 4),
                Arguments.of("tydzień od 12 maja", 4),
            )
        }

        @JvmStatic
        fun weeksOfADay(): List<Arguments> {
            return listOf(
                Arguments.of("week of 12 May 2027", found(5, WEEK_OF_MAY_12_2027)),
                Arguments.of(
                    "week of May 28",
                    foundWithoutYear(
                        4,
                        DateInterval(start = LocalDate.of(2027, 5, 28), end = LocalDate.of(2027, 6, 3)),
                    ),
                ),
                Arguments.of(
                    "week of Aug 5",
                    foundWithoutYear(
                        4,
                        DateInterval(start = LocalDate.of(2027, 8, 5), end = LocalDate.of(2027, 8, 11)),
                    ),
                ),
            )
        }

        private fun matchAtStart(text: String): DatePatternMatch? =
            WeekOfDayPatternMatcher.matchAt(PreorderTextNormalizer.words(text), 0, contextOf())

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
                patternName = PreorderDatePatternName.WEEK_OF_DAY,
            )

        private fun foundWithoutYear(matchedWordCount: Int, interval: DateInterval): DatePatternMatch =
            DatePatternMatch(
                matchedWordCount = matchedWordCount,
                interval = interval,
                patternName = PreorderDatePatternName.WEEK_OF_DAY,
                isYearInferred = true,
            )
    }
}
