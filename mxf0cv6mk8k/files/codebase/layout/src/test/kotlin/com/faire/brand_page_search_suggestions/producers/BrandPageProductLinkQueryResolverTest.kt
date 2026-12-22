package com.faire.brand_page_search_suggestions.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageProductLinkQueryResolverTest {
    @Test
    fun `replaces a typed prefix with the matching product name word`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("go", "Goose Stuffy")).isEqualTo("goose")
    }

    @Test
    fun `replaces every typed word with its matching product name word`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("maple c", "Maple Candle")).isEqualTo("maple candle")
    }

    @Test
    fun `keeps a fully typed word`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("maple candle", "Maple Candle")).isEqualTo("maple candle")
    }

    @Test
    fun `uses the first product name word when several words match`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("maple c", "Maple Candle Cup")).isEqualTo("maple candle")
        assertThat(BrandPageProductLinkQueryResolver.resolve("c", "Cup Candle")).isEqualTo("cup")
    }

    @Test
    fun `passes the typed terms through when a typed word matches no product name word`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("maple x", "Maple Candle")).isEqualTo("maple x")
    }

    @Test
    fun `keeps unmatched typed words without discarding matched replacements`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("ma X", "Maple Candle")).isEqualTo("maple X")
        assertThat(BrandPageProductLinkQueryResolver.resolve("X ma", "Maple Candle")).isEqualTo("X maple")
    }

    @Test
    fun `preserves typed word case when no product name words match`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("MYSTERY X", "Maple Candle")).isEqualTo("MYSTERY X")
    }

    @Test
    fun `preserves unmatched typed word punctuation alongside matched replacements`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("X!", "Maple Candle")).isEqualTo("X!")
        assertThat(BrandPageProductLinkQueryResolver.resolve("ma X!", "Maple Candle")).isEqualTo("maple X!")
        assertThat(BrandPageProductLinkQueryResolver.resolve("!!! ma", "Maple Candle")).isEqualTo("!!! maple")
    }

    @Test
    fun `splits all supported whitespace separators between typed words`() {
        assertThat(
            BrandPageProductLinkQueryResolver.resolve("  m\tc\nj\rs\u000Bt\u000Cf  ", "Maple Candle Jar Soy Tea Fragrance"),
        ).isEqualTo("maple candle jar soy tea fragrance")
    }

    @Test
    fun `matches regardless of case, accents and surrounding punctuation`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("CAFE m", "(Café) Mug, Large")).isEqualTo("café mug")
    }

    @Test
    fun `returns the trimmed query when it has no words`() {
        assertThat(BrandPageProductLinkQueryResolver.resolve("  ", "Goose Stuffy")).isEmpty()
    }
}
