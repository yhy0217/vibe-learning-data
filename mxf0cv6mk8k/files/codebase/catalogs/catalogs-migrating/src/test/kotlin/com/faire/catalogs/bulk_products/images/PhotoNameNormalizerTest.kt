package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoNameNormalizerTest {

    @ParameterizedTest
    @CsvSource(
        "AD2477-VR_BLACK.jpg, ad2477 vr black",
        "'  Blue   Mug  ', blue mug",
        "a__b--c _-d, a b c d",
        "_ab-.png, ab",
        "'B1 (3).jpg', b1 (3)",
        "B1(3).jpg, b1(3)",
        "'a+b.c,d/e', 'a+b.c,d/e'",
    )
    fun `normalize should lower case, trim and fold separator runs`(name: String, expected: String) {
        assertThat(PhotoNameNormalizer.normalize(name)).isEqualTo(expected)
    }

    @Test
    fun `normalize should apply NFKC so full-width and compatibility characters compare equal`() {
        assertThat(PhotoNameNormalizer.normalize("ＡＢ１－２.ＪＰＧ")).isEqualTo("ab1 2")
        assertThat(PhotoNameNormalizer.normalize("ﬁle\u00A0name\u3000x")).isEqualTo("file name x")
    }

    @ParameterizedTest
    @ValueSource(strings = ["mug.jpg", "mug.JPG", "mug.jpeg", "mug.png", "mug.gif", "mug.webp", "mug.heic", "mug.TIFF"])
    fun `normalize should strip an image extension in any case`(name: String) {
        assertThat(PhotoNameNormalizer.normalize(name)).isEqualTo("mug")
    }

    @Test
    fun `normalize should strip only one trailing extension`() {
        assertThat(PhotoNameNormalizer.normalize("a.jpg.jpg")).isEqualTo("a.jpg")
    }

    @ParameterizedTest
    @CsvSource("AB.123, ab.123", "mug.txt, mug.txt", "mug.jpg.zip, mug.jpg.zip", "mug, mug")
    fun `normalize should keep a dot that does not start an image extension`(name: String, expected: String) {
        assertThat(PhotoNameNormalizer.normalize(name)).isEqualTo(expected)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "_-_", ".jpg", "- .png"])
    fun `normalize should return null for a name that folds to nothing`(name: String) {
        assertThat(PhotoNameNormalizer.normalize(name)).isNull()
    }

    @ParameterizedTest
    @ValueSource(strings = ["12345", "123 456", "０１２"])
    fun `isDigitsOnly should be true for a stem of digits and separators`(name: String) {
        assertThat(PhotoNameNormalizer.isDigitsOnly(PhotoNameNormalizer.normalize(name)!!)).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["cv5000", "123a", "12.5", "(1)"])
    fun `isDigitsOnly should be false for a stem with anything other than digits`(name: String) {
        assertThat(PhotoNameNormalizer.isDigitsOnly(PhotoNameNormalizer.normalize(name)!!)).isFalse()
    }

    @Test
    fun `tokens should split a normalized name at its separators`() {
        assertThat(PhotoNameNormalizer.tokens("ad2477 vr black")).containsExactly("ad2477", "vr", "black")
    }
}
