package com.faire.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val IDEAL_SEO_DESCRIPTION_LENGTH = 160

@TagProductArea(ProductArea.SEO)
internal class ProductMetaDescriptionTruncatorTest {
    @Test
    fun `returns null for null description`() {
        assertThat(ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(null)).isNull()
    }

    @Test
    fun `returns null for blank description`() {
        assertThat(ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag("   ")).isNull()
    }

    @Test
    fun `returns null for empty description`() {
        assertThat(ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag("")).isNull()
    }

    @Test
    fun `returns full text when shorter than target`() {
        val shortText = "This is a short product description."

        assertThat(ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(shortText)).isEqualTo(shortText)
    }

    @Test
    fun `returns full text when exactly at target length`() {
        val exactText = "a".repeat(IDEAL_SEO_DESCRIPTION_LENGTH)

        assertThat(ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(exactText)).isEqualTo(exactText)
    }

    @Test
    fun `truncates at break closest to target length`() {
        val text =
            "First sentence here. Second sentence that continues. Third sentence goes on and on and on and on making it very long indeed to test the truncation logic properly."

        val result = ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(text)

        assertThat(result).isEqualTo(
            "First sentence here. Second sentence that continues. " +
                "Third sentence goes on and on and on and on making it very long indeed to test the truncation logic properly.",
        )
    }

    @Test
    fun `truncates at newline closest to target`() {
        val text =
            "First line of text\nSecond line of text\nThird line that is much longer and would exceed the target length if included in the result so it should be cut off"

        val result = ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(text)

        assertThat(result).isEqualTo(
            "First line of text Second line of text " +
                "Third line that is much longer and would exceed the target length if included in the result so it should be cut off",
        )
    }

    @Test
    fun `trims whitespace from result`() {
        val text = "   First sentence with leading whitespace.   \n   Second sentence with more whitespace.    "

        val result = ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(text)

        assertThat(result).isNotNull()
        assertThat(result?.startsWith(" ")).isFalse()
        assertThat(result?.endsWith(" ")).isFalse()
        assertThat(result).isEqualTo("First sentence with leading whitespace. Second sentence with more whitespace.")
    }

    @Test
    fun `replaces newlines with spaces in short descriptions`() {
        val text = "First line\nSecond line\nThird line"

        val result = ProductMetaDescriptionTruncator.truncateDescriptionForMetaTag(text)

        assertThat(result).isEqualTo("First line Second line Third line")
        assertThat(result?.contains("\n")).isFalse()
    }
}
