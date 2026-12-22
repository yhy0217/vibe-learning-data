package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

private const val COMPOSED_PRECOMMANDE = "Pr\u00e9commande"
private const val DECOMPOSED_PRECOMMANDE = "Pre\u0301commande"

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderKeywordMatcherTest {
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        textBlock = """
            Linen Shirt (PREORDER!)          | preorder
            Linen Shirt - preorder           | PreOrder
            Pre-Order: Linen Shirt           | pre order
            Linen Shirt pre_order            | pre-order
            Ships soon, pre   order now      | Pre-Order
            Coming Soon Linen Shirt          | coming soon
            Linen Shirt / Pre-Order / Blue   | pre-order
            Précommande chemise              | précommande
            preorder                         | preorder
            Pre-Order linen shirt            | preorder
            Pre order linen shirt            | preorder
            Preorder linen shirt             | pre-order
            Linen Shirt comingsoon           | coming soon""",
    )
    fun `matches keywords ignoring case, punctuation and separators`(text: String, keyword: String) {
        assertThat(PreorderKeywordMatcher.matchesAny(text, keywordsOf(keyword))).isTrue()
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        textBlock = """
            Preordered items ship next week  | preorder
            Nonpreorder linen shirt          | preorder
            Pre-ordered items ship soon      | preorder
            Pre orders open soon             | pre-order
            Coming later this soon           | coming soon
            Linen Shirt                      | preorder""",
    )
    fun `only matches whole words and phrases`(text: String, keyword: String) {
        assertThat(PreorderKeywordMatcher.matchesAny(text, keywordsOf(keyword))).isFalse()
    }

    @Test
    fun `matches when any one of the keywords matches`() {
        val matches = PreorderKeywordMatcher.matchesAny(
            text = "Linen Shirt - Coming Soon",
            keywords = keywordsOf("preorder", "coming soon", "backorder"),
        )

        assertThat(matches).isTrue()
    }

    @ParameterizedTest
    @MethodSource("accentedValuesAndKeywords")
    fun `matches and equals keywords ignoring accents`(value: String, keyword: String) {
        assertThat(PreorderKeywordMatcher.matchesAny("Chemise $value", keywordsOf(keyword))).isTrue()
        assertThat(PreorderKeywordMatcher.equalsAny(value, keywordsOf(keyword))).isTrue()
    }

    @Test
    fun `does not match when there are no keywords`() {
        assertThat(PreorderKeywordMatcher.matchesAny("Preorder linen shirt", keywordsOf())).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "!!!", "-"])
    fun `ignores keywords with no letters or digits`(keyword: String) {
        assertThat(PreorderKeywordMatcher.matchesAny("Preorder - linen shirt!!!", keywordsOf(keyword))).isFalse()
    }

    @Test
    fun `does not match empty text`() {
        assertThat(PreorderKeywordMatcher.matchesAny("", keywordsOf("preorder"))).isFalse()
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        textBlock = """
            preorder                         | preorder
            Pre-Order                        | preorder
            PRE ORDER!                       | pre-order
            Coming Soon                      | comingsoon""",
    )
    fun `equals keywords ignoring case, punctuation and separators`(value: String, keyword: String) {
        assertThat(PreorderKeywordMatcher.equalsAny(value, keywordsOf(keyword))).isTrue()
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        textBlock = """
            Preorder - March                 | preorder
            preorders                        | preorder
            summer                           | preorder""",
    )
    fun `only equals keywords that cover the whole value`(value: String, keyword: String) {
        assertThat(PreorderKeywordMatcher.equalsAny(value, keywordsOf(keyword))).isFalse()
    }

    @Test
    fun `equals when any one of the keywords equals the value`() {
        assertThat(PreorderKeywordMatcher.equalsAny("Pre-Order", keywordsOf("coming soon", "preorder"))).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "!!!"])
    fun `does not equal keywords when the value has no letters or digits`(value: String) {
        assertThat(PreorderKeywordMatcher.equalsAny(value, keywordsOf("", "preorder"))).isFalse()
    }

    @Test
    fun `keywords are normalized once, dropping keywords with no letters or digits`() {
        val keywords = keywordsOf("Pre-Order", "PREORDER", "Coming Soon!", "", "!!!")

        with(keywords) {
            assertThat(compactKeywords).containsExactlyInAnyOrder("preorder", "comingsoon")
            assertThat(maxKeywordLength).isEqualTo("comingsoon".length)
        }
    }

    @Test
    fun `keywords built from no keywords are empty`() {
        with(keywordsOf()) {
            assertThat(compactKeywords).isEmpty()
            assertThat(maxKeywordLength).isEqualTo(0)
        }
    }

    @Test
    fun `has no distance to the end when no keyword matches`() {
        assertThat(distanceFromLastKeywordMatchToEnd("Linen shirt ships soon", "preorder")).isNull()
    }

    @Test
    fun `has no distance to the end when there are no keywords`() {
        assertThat(distanceFromLastKeywordMatchToEnd("Preorder linen shirt")).isNull()
    }

    @Test
    fun `is zero words from the end when the keyword is the last word`() {
        assertThat(distanceFromLastKeywordMatchToEnd("Linen Shirt Preorder", "pre-order")).isEqualTo(0)
    }

    @Test
    fun `counts the words after a single word keyword`() {
        assertThat(distanceFromLastKeywordMatchToEnd("Preorder linen shirt", "preorder")).isEqualTo(2)
    }

    @Test
    fun `counts from the end of a keyword spanning several words`() {
        assertThat(distanceFromLastKeywordMatchToEnd("Coming soon linen shirt", "coming soon")).isEqualTo(2)
    }

    @Test
    fun `counts from the keyword match that ends last`() {
        val distance = distanceFromLastKeywordMatchToEnd(
            "coming soon pre order now expected",
            "coming soon",
            "preorder",
        )

        assertThat(distance).isEqualTo(2)
    }

    @Test
    fun `counts from the later end of overlapping keyword matches`() {
        assertThat(distanceFromLastKeywordMatchToEnd("Pre order by", "preorder", "order by")).isEqualTo(0)
    }

    @Test
    fun `ignores words that only join to a keyword past its length`() {
        assertThat(distanceFromLastKeywordMatchToEnd("Preorders open", "preorder")).isNull()
    }

    @Test
    fun `gives the keyword that ends last in its compact form`() {
        assertThat(lastKeywordMatch("Coming soon: Pre-Order now", "soon", "preorder")).isEqualTo(
            KeywordMatch(compactKeyword = "preorder", wordsAfterMatch = 1),
        )
    }

    @Test
    fun `gives the longer keyword when two keywords end on the same word`() {
        assertThat(lastKeywordMatch("Coming soon", "soon", "coming soon")).isEqualTo(
            KeywordMatch(compactKeyword = "comingsoon", wordsAfterMatch = 0),
        )
    }

    @Test
    fun `adding keywords unions both keyword sets`() {
        val keywords = keywordsOf("Pre-Order", "coming soon") + keywordsOf("preorder", "Ships")

        with(keywords) {
            assertThat(compactKeywords).containsExactlyInAnyOrder("preorder", "comingsoon", "ships")
            assertThat(maxKeywordLength).isEqualTo("comingsoon".length)
        }
    }

    private fun distanceFromLastKeywordMatchToEnd(text: String, vararg keywords: String): Int? {
        return lastKeywordMatch(text, *keywords)?.wordsAfterMatch
    }

    private fun lastKeywordMatch(text: String, vararg keywords: String): KeywordMatch? {
        return PreorderKeywordMatcher.lastKeywordMatch(
            words = PreorderTextNormalizer.words(text),
            keywords = keywordsOf(*keywords),
        )
    }

    private fun keywordsOf(vararg keywords: String): PreorderKeywords = PreorderKeywords.of(keywords.toList())

    companion object {
        @JvmStatic
        fun accentedValuesAndKeywords(): List<Arguments> {
            return listOf(
                Arguments.of(COMPOSED_PRECOMMANDE, "precommande"),
                Arguments.of("precommande", COMPOSED_PRECOMMANDE),
                Arguments.of(DECOMPOSED_PRECOMMANDE, COMPOSED_PRECOMMANDE),
                Arguments.of(COMPOSED_PRECOMMANDE, DECOMPOSED_PRECOMMANDE),
                Arguments.of("\u0141\u00f3d\u017a", "lodz"),
            )
        }
    }
}
