package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val GRINNING_FACE = "\uD83D\uDE00"
private const val TAG_LATIN_CAPITAL_A = "\uDB40\uDC41"
private const val TAG_LANGUAGE = "\uDB40\uDC01"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class LoggedFileNameEscaperTest {

    @Test
    fun `escapes bidi marks and line breaks so the name stays on one line and reads as stored`() {
        val escaped = LoggedFileNameEscaper.escape("invoice\u202Egpj.exe\r\nfake log line.jpg")

        assertThat(escaped).isEqualTo("invoice\\u202egpj.exe\\u000d\\u000afake log line.jpg")
        assertThat(escaped).doesNotContain("\u202E", "\r", "\n")
    }

    @Test
    fun `escapes other control and format characters and keeps ordinary text, including non-Latin letters`() {
        assertThat(LoggedFileNameEscaper.escape("a\u0007b\u200Bc\u2066d\uFEFF.jpg")).isEqualTo("a\\u0007b\\u200bc\\u2066d\\ufeff.jpg")
        assertThat(LoggedFileNameEscaper.escape("Café 帽子 (1).jpg")).isEqualTo("Café 帽子 (1).jpg")
    }

    @Test
    fun `escapes line and paragraph separators`() {
        assertThat(LoggedFileNameEscaper.escape("a\u2028b\u2029c.jpg")).isEqualTo("a\\u2028b\\u2029c.jpg")
    }

    @Test
    fun `escapes tag characters above U+FFFF in braces and keeps other supplementary characters`() {
        val escaped = LoggedFileNameEscaper.escape("shirt$TAG_LANGUAGE$TAG_LATIN_CAPITAL_A$GRINNING_FACE.jpg")

        assertThat(escaped).isEqualTo("shirt\\u{e0001}\\u{e0041}$GRINNING_FACE.jpg")
    }

    @Test
    fun `escapes a lone surrogate`() {
        assertThat(LoggedFileNameEscaper.escape("a\uD83Db\uDE00.jpg")).isEqualTo("a\\ud83db\\ude00.jpg")
    }

    @Test
    fun `keeps the first 100 code points before escaping`() {
        val escaped = LoggedFileNameEscaper.escape("bad\u202E" + "x".repeat(200) + ".jpg")

        assertThat(escaped).isEqualTo("bad\\u202e" + "x".repeat(96))
    }

    @Test
    fun `counts a surrogate pair as one code point and never cuts it in half`() {
        assertThat(LoggedFileNameEscaper.escape("x".repeat(99) + GRINNING_FACE + "y")).isEqualTo("x".repeat(99) + GRINNING_FACE)
        assertThat(LoggedFileNameEscaper.escape("x".repeat(99) + TAG_LATIN_CAPITAL_A + "y"))
            .isEqualTo("x".repeat(99) + "\\u{e0041}")
    }

    @Test
    fun `returns an empty string for an empty name`() {
        assertThat(LoggedFileNameEscaper.escape("")).isEmpty()
    }
}
