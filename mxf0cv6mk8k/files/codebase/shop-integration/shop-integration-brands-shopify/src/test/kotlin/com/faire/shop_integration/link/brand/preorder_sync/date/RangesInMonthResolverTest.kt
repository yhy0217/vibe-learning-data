package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PREORDERS)
internal class RangesInMonthResolverTest {
    @ParameterizedTest
    @MethodSource("writtenRangesInMonth")
    fun `reads a written range in a month in every supported language`(
        text: String,
        expectedMatch: RangesInMonthMatch,
    ) {
        assertThat(rangesInMonthAtStart(text)).isEqualTo(expectedMatch)
    }

    @ParameterizedTest
    @MethodSource("numberedWeeks")
    fun `reads a numbered week with or without an ordinal suffix`(text: String, expectedMatch: RangesInMonthMatch) {
        assertThat(rangesInMonthAtStart(text)).isEqualTo(expectedMatch)
    }

    @ParameterizedTest
    @ValueSource(strings = ["5th week of March", "0 week of March", "12th week of March", "2nd of March", "2x week"])
    fun `does not read a number as a week unless it is one to four followed by a word meaning week`(text: String) {
        assertThat(rangesInMonthAtStart(text)).isNull()
    }

    @ParameterizedTest
    @MethodSource("connectedRangesInMonth")
    fun `reads two ranges in a month joined with or without a connector`(
        text: String,
        expectedMatch: RangesInMonthMatch,
    ) {
        assertThat(rangesInMonthAtStart(text)).isEqualTo(expectedMatch)
    }

    @Test
    fun `does not prohibit reversed ranges`() {
        assertThat(rangesInMonthAtStart("late to early March")).isEqualTo(
            RangesInMonthMatch(
                firstRangeInMonth = RangeInMonth.LATE,
                lastRangeInMonth = RangeInMonth.EARLY,
                indexAfterLastRange = 3,
            ),
        )
    }

    @Test
    fun `returns a single range when the second range is missing`() {
        assertThat(rangesInMonthAtStart("early to March"))
            .isEqualTo(singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1))
    }

    @Test
    fun `reads a range in a month that starts after the first word`() {
        val words = PreorderTextNormalizer.words("Ships end of April")

        assertThat(RangesInMonthResolver.rangesInMonthAt(words, 1))
            .isEqualTo(singleRange(RangeInMonth.LATE, indexAfterLastRange = 3))
    }

    @ParameterizedTest
    @ValueSource(strings = ["spring", "start March", "the middle", "March", "week of May 12"])
    fun `does not read text that does not start with a range in a month`(text: String) {
        assertThat(rangesInMonthAtStart(text)).isNull()
    }

    @Test
    fun `resolves range when month word is missing`() {
        val words = PreorderTextNormalizer.words("Ships early")

        assertThat(RangesInMonthResolver.rangesInMonthAt(words, words.size)).isNull()
        assertThat(RangesInMonthResolver.rangesInMonthAt(words, 1))
            .isEqualTo(singleRange(RangeInMonth.EARLY, indexAfterLastRange = 2))
    }

    companion object {
        @JvmStatic
        fun writtenRangesInMonth(): List<Arguments> {
            return listOf(
                Arguments.of("early March", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1)),
                Arguments.of("beginning of March", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 2)),
                Arguments.of("start of March", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 2)),
                Arguments.of("mid-March", singleRange(RangeInMonth.MID, indexAfterLastRange = 1)),
                Arguments.of("middle of March", singleRange(RangeInMonth.MID, indexAfterLastRange = 2)),
                Arguments.of("late March", singleRange(RangeInMonth.LATE, indexAfterLastRange = 1)),
                Arguments.of("end of April", singleRange(RangeInMonth.LATE, indexAfterLastRange = 2)),
                Arguments.of("second week of May", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("last week of March", singleRange(RangeInMonth.LAST_WEEK, indexAfterLastRange = 3)),
                Arguments.of("début mars", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1)),
                Arguments.of("mi-mars", singleRange(RangeInMonth.MID, indexAfterLastRange = 1)),
                Arguments.of("fin d'avril", singleRange(RangeInMonth.LATE, indexAfterLastRange = 2)),
                Arguments.of("première semaine de mars", singleRange(RangeInMonth.FIRST_WEEK, indexAfterLastRange = 3)),
                Arguments.of("deuxième semaine de mai", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("Anfang März", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1)),
                Arguments.of("Mitte März", singleRange(RangeInMonth.MID, indexAfterLastRange = 1)),
                Arguments.of("Ende April", singleRange(RangeInMonth.LATE, indexAfterLastRange = 1)),
                Arguments.of("zweite Woche im Mai", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("inizio marzo", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1)),
                Arguments.of("primi di marzo", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 2)),
                Arguments.of("metà marzo", singleRange(RangeInMonth.MID, indexAfterLastRange = 1)),
                Arguments.of("fine aprile", singleRange(RangeInMonth.LATE, indexAfterLastRange = 1)),
                Arguments.of("seconda settimana di maggio", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("principios de marzo", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 2)),
                Arguments.of("mediados de marzo", singleRange(RangeInMonth.MID, indexAfterLastRange = 2)),
                Arguments.of("finales de abril", singleRange(RangeInMonth.LATE, indexAfterLastRange = 2)),
                Arguments.of("segunda semana de mayo", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("início de março", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 2)),
                Arguments.of("meados de março", singleRange(RangeInMonth.MID, indexAfterLastRange = 2)),
                Arguments.of("final de abril", singleRange(RangeInMonth.LATE, indexAfterLastRange = 2)),
                Arguments.of("última semana de maio", singleRange(RangeInMonth.LAST_WEEK, indexAfterLastRange = 3)),
                Arguments.of("begin maart", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1)),
                Arguments.of("midden maart", singleRange(RangeInMonth.MID, indexAfterLastRange = 1)),
                Arguments.of("eind april", singleRange(RangeInMonth.LATE, indexAfterLastRange = 1)),
                Arguments.of("tweede week van mei", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("början av mars", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 2)),
                Arguments.of("mitten av mars", singleRange(RangeInMonth.MID, indexAfterLastRange = 2)),
                Arguments.of("slutet av april", singleRange(RangeInMonth.LATE, indexAfterLastRange = 2)),
                Arguments.of("andra veckan i maj", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("primo marts", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1)),
                Arguments.of("midten af marts", singleRange(RangeInMonth.MID, indexAfterLastRange = 2)),
                Arguments.of("ultimo april", singleRange(RangeInMonth.LATE, indexAfterLastRange = 1)),
                Arguments.of("anden uge af maj", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("początek marca", singleRange(RangeInMonth.EARLY, indexAfterLastRange = 1)),
                Arguments.of("połowa marca", singleRange(RangeInMonth.MID, indexAfterLastRange = 1)),
                Arguments.of("koniec kwietnia", singleRange(RangeInMonth.LATE, indexAfterLastRange = 1)),
                Arguments.of("drugi tydzień maja", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 2)),
            )
        }

        @JvmStatic
        fun numberedWeeks(): List<Arguments> {
            return listOf(
                Arguments.of("1st week of March", singleRange(RangeInMonth.FIRST_WEEK, indexAfterLastRange = 3)),
                Arguments.of("2nd week of May", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("3rd week of March", singleRange(RangeInMonth.THIRD_WEEK, indexAfterLastRange = 3)),
                Arguments.of("4th week of March", singleRange(RangeInMonth.FOURTH_WEEK, indexAfterLastRange = 3)),
                Arguments.of("1re semaine de mars", singleRange(RangeInMonth.FIRST_WEEK, indexAfterLastRange = 3)),
                Arguments.of("1er semaine de mars", singleRange(RangeInMonth.FIRST_WEEK, indexAfterLastRange = 3)),
                Arguments.of("2e semaine de mai", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("2a semana de maio", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("2ª semana de mayo", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("3º semana de março", singleRange(RangeInMonth.THIRD_WEEK, indexAfterLastRange = 3)),
                Arguments.of("3o semana de março", singleRange(RangeInMonth.THIRD_WEEK, indexAfterLastRange = 3)),
                Arguments.of("2. Woche im Mai", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("2 week of May", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 3)),
                Arguments.of("2 tydzień maja", singleRange(RangeInMonth.SECOND_WEEK, indexAfterLastRange = 2)),
            )
        }

        @JvmStatic
        fun connectedRangesInMonth(): List<Arguments> {
            return listOf(
                Arguments.of(
                    "mid to late March",
                    rangeOf(RangeInMonth.MID, RangeInMonth.LATE, indexAfterLastRange = 3),
                ),
                Arguments.of(
                    "early-mid March",
                    rangeOf(RangeInMonth.EARLY, RangeInMonth.MID, indexAfterLastRange = 2),
                ),
                Arguments.of(
                    "mid through end of March",
                    rangeOf(RangeInMonth.MID, RangeInMonth.LATE, indexAfterLastRange = 4),
                ),
                Arguments.of(
                    "2nd week to 3rd week of March",
                    rangeOf(RangeInMonth.SECOND_WEEK, RangeInMonth.THIRD_WEEK, indexAfterLastRange = 6),
                ),
                Arguments.of("mi à fin mars", rangeOf(RangeInMonth.MID, RangeInMonth.LATE, indexAfterLastRange = 3)),
                Arguments.of(
                    "Anfang bis Mitte März",
                    rangeOf(RangeInMonth.EARLY, RangeInMonth.MID, indexAfterLastRange = 3),
                ),
                Arguments.of(
                    "mediados a finales de marzo",
                    rangeOf(RangeInMonth.MID, RangeInMonth.LATE, indexAfterLastRange = 4),
                ),
                Arguments.of(
                    "meados a final de março",
                    rangeOf(RangeInMonth.MID, RangeInMonth.LATE, indexAfterLastRange = 4),
                ),
                Arguments.of(
                    "metà a fine marzo",
                    rangeOf(RangeInMonth.MID, RangeInMonth.LATE, indexAfterLastRange = 3),
                ),
                Arguments.of(
                    "begin tot midden maart",
                    rangeOf(RangeInMonth.EARLY, RangeInMonth.MID, indexAfterLastRange = 3),
                ),
                Arguments.of(
                    "början till mitten av mars",
                    rangeOf(RangeInMonth.EARLY, RangeInMonth.MID, indexAfterLastRange = 4),
                ),
                Arguments.of(
                    "primo til medio marts",
                    rangeOf(RangeInMonth.EARLY, RangeInMonth.MID, indexAfterLastRange = 3),
                ),
                Arguments.of(
                    "połowa do końca marca",
                    rangeOf(RangeInMonth.MID, RangeInMonth.LATE, indexAfterLastRange = 3),
                ),
            )
        }

        private fun rangesInMonthAtStart(text: String): RangesInMonthMatch? =
            RangesInMonthResolver.rangesInMonthAt(PreorderTextNormalizer.words(text), 0)

        private fun singleRange(rangeInMonth: RangeInMonth, indexAfterLastRange: Int): RangesInMonthMatch =
            rangeOf(first = rangeInMonth, last = rangeInMonth, indexAfterLastRange = indexAfterLastRange)

        private fun rangeOf(first: RangeInMonth, last: RangeInMonth, indexAfterLastRange: Int): RangesInMonthMatch {
            return RangesInMonthMatch(
                firstRangeInMonth = first,
                lastRangeInMonth = last,
                indexAfterLastRange = indexAfterLastRange,
            )
        }
    }
}
