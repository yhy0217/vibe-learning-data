package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val MID_JANUARY_2027 = LocalDate.of(2027, 1, 15)
private const val MAX_PRECEDING_WORDS = 5

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderTextDateCandidateFinderTest {
    @Test
    fun `reads a day month and year as one day rather than a shorter date plus a stray number`() {
        assertThat(find("march 1 2027")).containsExactly(
            PreorderTextDateCandidate(
                precedingWords = listOf(),
                interval = DateInterval.ofDay(LocalDate.of(2027, 3, 1)),
                patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
            ),
        )
    }

    @Test
    fun `reads a month and day as one day rather than a month plus a stray number`() {
        assertThat(find("Ships March 1")).containsExactly(
            PreorderTextDateCandidate(
                precedingWords = listOf("ships"),
                interval = DateInterval.ofDay(LocalDate.of(2027, 3, 1)),
                patternName = PreorderDatePatternName.MONTH_DAY_WITHOUT_YEAR,
            ),
        )
    }

    @Test
    fun `reads a lone month name anywhere in the text`() {
        assertThat(find("Ships in March, order now")).containsExactly(
            PreorderTextDateCandidate(
                precedingWords = listOf("ships", "in"),
                interval = DateInterval.ofMonth(YearMonth.of(2027, Month.MARCH)),
                patternName = PreorderDatePatternName.MONTH_WITHOUT_YEAR,
            ),
        )
    }

    @Test
    fun `does not read a month next to a rejected year as a whole month`() {
        assertThat(find("Ships March 2019")).isEmpty()
    }

    @Test
    fun `gives one candidate per date with the words just before each`() {
        val candidates = find("Ships March 2027, order by Jan 1 2027", maxPrecedingWordsToCapture = 3)

        assertThat(candidates).containsExactly(
            PreorderTextDateCandidate(
                precedingWords = listOf("ships"),
                interval = DateInterval.ofMonth(YearMonth.of(2027, Month.MARCH)),
                patternName = PreorderDatePatternName.MONTH_YEAR,
            ),
            PreorderTextDateCandidate(
                precedingWords = listOf("2027", "order", "by"),
                interval = DateInterval.ofDay(LocalDate.of(2027, 1, 1)),
                patternName = PreorderDatePatternName.MONTH_DAY_YEAR,
            ),
        )
    }

    @Test
    fun `captures at most the requested number of preceding words`() {
        val candidates = find("Pre order now, ships March 2027", maxPrecedingWordsToCapture = 2)

        assertThat(candidates.single().precedingWords).containsExactly("now", "ships")
    }

    @Test
    fun `captures fewer preceding words when the date is near the start of the text`() {
        val candidates = find("Ships March 2027", maxPrecedingWordsToCapture = 2)

        assertThat(candidates.single().precedingWords).containsExactly("ships")
    }

    @Test
    fun `places a date with no year from today`() {
        assertThat(find("Ships Jul 15").single().interval).isEqualTo(DateInterval.ofDay(LocalDate.of(2027, 7, 15)))
    }

    @Test
    fun `reads a numeric date in the brand's numeric date order`() {
        val candidates = find("Ships 03/04/2027", numericDateOrder = NumericDateOrder.DAY_FIRST)

        assertThat(candidates.single().interval).isEqualTo(DateInterval.ofDay(LocalDate.of(2027, 4, 3)))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "Linen shirt in blue, size 2"])
    fun `finds nothing in text with no date`(text: String) {
        assertThat(find(text)).isEmpty()
    }

    private fun find(
        text: String,
        numericDateOrder: NumericDateOrder = NumericDateOrder.MONTH_FIRST,
        maxPrecedingWordsToCapture: Int = MAX_PRECEDING_WORDS,
    ): List<PreorderTextDateCandidate> {
        return PreorderTextDateCandidateFinder.find(
            words = PreorderTextNormalizer.words(text),
            today = MID_JANUARY_2027,
            numericDateOrder = numericDateOrder,
            maxPrecedingWordsToCapture = maxPrecedingWordsToCapture,
        )
    }
}
