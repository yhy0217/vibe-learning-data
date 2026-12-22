package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderTextNormalizer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PREORDERS)
internal class FalseMonthNameDetectorTest {
    @ParameterizedTest
    @ValueSource(strings = ["may take", "may be", "may vary", "may ship", "may not", "May arrive"])
    fun `reads may followed by a verb as a false month name`(text: String) {
        assertThat(FalseMonthNameDetector.isFalseMonthNameAt(PreorderTextNormalizer.words(text), 0)).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["may", "may order", "may 2027", "may 5", "march take", "take may"])
    fun `does not read a month name as false unless a listed word follows it`(text: String) {
        assertThat(FalseMonthNameDetector.isFalseMonthNameAt(PreorderTextNormalizer.words(text), 0)).isFalse()
    }

    @Test
    fun `reads a false month name at an index after the first word`() {
        val words = PreorderTextNormalizer.words("Delivery times may take up to a week")

        assertThat(FalseMonthNameDetector.isFalseMonthNameAt(words, 2)).isTrue()
        assertThat(FalseMonthNameDetector.isFalseMonthNameAt(words, 1)).isFalse()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "Ships in May, ship dates vary",
            "Ships in May. See details",
            "Ships May. Not returnable",
            "Order by May, take 10% off",
            "Available until May, still in stock",
            "Arrives early May. Ship dates vary",
            "Arrives mid-May. Ship dates vary",
            "Arrives late May. Ship dates vary",
            "Arrives end of May. Ship dates vary",
            "Ships April to May. Ship dates vary",
        ],
    )
    fun `reads may as the month when a word leading into a date comes before it`(text: String) {
        val words = PreorderTextNormalizer.words(text)

        assertThat(FalseMonthNameDetector.isFalseMonthNameAt(words, words.indexOf("may"))).isFalse()
    }

    @Test
    fun `reads may as a false month name after a day number`() {
        val words = PreorderTextNormalizer.words("Orders of 10 may take 2 weeks")

        assertThat(FalseMonthNameDetector.isFalseMonthNameAt(words, words.indexOf("may"))).isTrue()
    }

    @Test
    fun `does not read past the end of the words`() {
        val words = PreorderTextNormalizer.words("Ships in may")

        assertThat(FalseMonthNameDetector.isFalseMonthNameAt(words, words.size)).isFalse()
    }
}
