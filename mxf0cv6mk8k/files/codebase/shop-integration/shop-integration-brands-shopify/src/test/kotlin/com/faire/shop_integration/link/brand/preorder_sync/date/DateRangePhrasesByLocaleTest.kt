package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DateRangePhrase
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.DateRangePhrasesByLocale
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private val PHRASES = DateRangePhrasesByLocale.PHRASES_ORDERED_LONGEST_FIRST
private val DASH_PHRASE = DateRangePhrase(wordsBeforeStartDate = listOf(), wordsBetweenDates = listOf())

@TagProductArea(ProductArea.PREORDERS)
internal class DateRangePhrasesByLocaleTest {
    @ParameterizedTest
    @CsvSource(
        textBlock = """
            to,         to
            jusqu'au,   jusqu au
            à,          a
            até,        ate
            t/m,        t m
            tot en met, tot en met
            fino al,    fino al""",
    )
    fun `reads the words between the dates of a template as normalized words`(
        templateWords: String,
        expectedWordsBetweenDates: String,
    ) {
        assertThat(PHRASES).describedAs("template {start} %s {end}", templateWords).contains(
            DateRangePhrase(wordsBeforeStartDate = listOf(), wordsBetweenDates = expectedWordsBetweenDates.split(" ")),
        )
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            between,  and
            entre,    et
            zwischen, und
            entre,    y
            tra,      e
            fra,      e
            entre,    e
            tussen,   en
            mellan,   och
            mellem,   og
            miedzy,   a
            miedzy,   i""",
    )
    fun `reads a between and template as words before the start date and between the dates`(
        wordBeforeStartDate: String,
        wordBetweenDates: String,
    ) {
        assertThat(PHRASES).contains(
            DateRangePhrase(
                wordsBeforeStartDate = listOf(wordBeforeStartDate),
                wordsBetweenDates = listOf(wordBetweenDates),
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["and", "et", "und", "y", "e", "en", "och", "og", "i"])
    fun `has no phrase that joins two dates with a bare and word`(andWord: String) {
        assertThat(PHRASES).doesNotContain(
            DateRangePhrase(wordsBeforeStartDate = listOf(), wordsBetweenDates = listOf(andWord)),
        )
    }

    @Test
    fun `orders phrases from the most words to the fewest`() {
        assertThat(PHRASES.map { phrase -> phrase.wordsBeforeStartDate.size + phrase.wordsBetweenDates.size })
            .isSortedAccordingTo(reverseOrder())
    }

    @Test
    fun `puts the dash phrase, with no words, last`() {
        assertThat(PHRASES.last()).isEqualTo(DASH_PHRASE)
    }

    @Test
    fun `keeps one copy of a phrase shared by several languages`() {
        assertThat(PHRASES).doesNotHaveDuplicates()
    }
}
