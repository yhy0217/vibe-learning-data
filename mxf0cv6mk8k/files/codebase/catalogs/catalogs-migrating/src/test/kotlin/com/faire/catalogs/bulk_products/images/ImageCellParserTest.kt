package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val CDN = "https://cdn.example.com"
private const val URL_A = "$CDN/a.jpg"
private const val URL_B = "$CDN/b.jpg"
private const val CLOUDINARY_URL_A = "https://img.example.com/upload/w_100,h_100,c_fill/a.jpg"
private const val CLOUDINARY_URL_B = "https://img.example.com/upload/w_100,h_100,c_fill/b.jpg"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageCellParserTest {

    @Test
    fun `parse should return a single URL`() {
        assertThat(ImageCellParser.parse(URL_A)).containsExactly(url(URL_A))
    }

    @ParameterizedTest
    @ValueSource(strings = [",", ", ", ";", " | ", "\n", "\r\n", " ", "\u00A0", "\t", ",,"])
    fun `parse should split two URLs on a separator`(separator: String) {
        assertThat(ImageCellParser.parse("$URL_A$separator$URL_B")).containsExactly(url(URL_A), url(URL_B))
    }

    @Test
    fun `parse should keep commas inside a URL path`() {
        assertThat(ImageCellParser.parse(CLOUDINARY_URL_A)).containsExactly(url(CLOUDINARY_URL_A))
    }

    @Test
    fun `parse should split URLs with commas inside their paths`() {
        assertThat(ImageCellParser.parse("$CLOUDINARY_URL_A,$CLOUDINARY_URL_B"))
            .containsExactly(url(CLOUDINARY_URL_A), url(CLOUDINARY_URL_B))
    }

    @Test
    fun `parse should keep commas inside a URL query`() {
        val cell = "$URL_A?v=3&crop=10,20,30,40"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @Test
    fun `parse should keep a URL nested in a query parameter inside its proxy URL`() {
        val cell = "https://wsrv.nl/?url=$URL_A&w=800"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @Test
    fun `parse should keep a URL nested in a path inside its proxy URL`() {
        val cell = "https://proxy.example.com/$URL_A"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @Test
    fun `parse should keep a Dropbox share URL whole`() {
        val cell = "https://www.dropbox.com/scl/fi/abc123/a.jpg?rlkey=xyz&dl=0"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @Test
    fun `parse should drop a trailing period after a URL`() {
        assertThat(ImageCellParser.parse("$URL_A.")).containsExactly(url(URL_A))
    }

    @Test
    fun `parse should drop parentheses around a URL`() {
        assertThat(ImageCellParser.parse("($URL_A)")).containsExactly(url(URL_A))
    }

    @Test
    fun `parse should keep balanced parentheses inside a URL`() {
        val cell = "$CDN/photo_(1).jpg"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @Test
    fun `parse should drop quotes around URLs`() {
        assertThat(ImageCellParser.parse("\"$URL_A\", \"$URL_B\"")).containsExactly(url(URL_A), url(URL_B))
    }

    @Test
    fun `parse should drop empty items between and after URLs`() {
        assertThat(ImageCellParser.parse("$URL_A,,$URL_B;")).containsExactly(url(URL_A), url(URL_B))
    }

    @Test
    fun `parse should encode a space in a URL path when the URL ends in an image file name`() {
        assertThat(ImageCellParser.parse("$CDN/my photo.jpg")).containsExactly(url("$CDN/my%20photo.jpg"))
    }

    @Test
    fun `parse should not join text after a space to a URL that already ends in an image file name`() {
        assertThat(ImageCellParser.parse("$URL_A photo.jpg"))
            .containsExactly(url(URL_A), fileName("photo.jpg", "photo.jpg"))
    }

    @Test
    fun `parse should not join a file name after a space when it is an uploaded file name`() {
        assertThat(ImageCellParser.parse("$CDN/img/front photo.jpg", uploadedFileNames = setOf("photo.jpg")))
            .containsExactly(url("$CDN/img/front"), fileName("photo.jpg", "photo.jpg"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["12345", "9f86d081884c7d65", "123e4567-e89b-12d3-a456-426614174000"])
    fun `parse should not join a file name after a space to a URL ending in an id`(id: String) {
        assertThat(ImageCellParser.parse("$CDN/img/$id photo.jpg"))
            .containsExactly(url("$CDN/img/$id"), fileName("photo.jpg", "photo.jpg"))
    }

    @Test
    fun `parse should not join a file name after a space to a URL ending in a slash`() {
        assertThat(ImageCellParser.parse("$CDN/img/ photo.jpg"))
            .containsExactly(url("$CDN/img/"), fileName("photo.jpg", "photo.jpg"))
    }

    @Test
    fun `parse should not join a file name after a space to a URL without a path`() {
        assertThat(ImageCellParser.parse("$CDN photo.jpg"))
            .containsExactly(url(CDN), fileName("photo.jpg", "photo.jpg"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["10 oz mug.jpg", "2024 catalog.jpg"])
    fun `parse should join a file name starting with a short number to its URL`(name: String) {
        assertThat(ImageCellParser.parse("$CDN/img/$name"))
            .containsExactly(url("$CDN/img/${name.replace(" ", "%20")}"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["blue", "IMG", "facade"])
    fun `parse should join a file name after a space to a URL ending in a word`(word: String) {
        assertThat(ImageCellParser.parse("$CDN/img/$word photo.jpg")).containsExactly(url("$CDN/img/$word%20photo.jpg"))
    }

    @Test
    fun `parse should not join a file name after a space to a URL with a query`() {
        assertThat(ImageCellParser.parse("https://images.example.com/abc?id=1 photo.jpg"))
            .containsExactly(url("https://images.example.com/abc?id=1"), fileName("photo.jpg", "photo.jpg"))
    }

    @Test
    fun `parse should not join a URL without a scheme after a space to a URL`() {
        assertThat(ImageCellParser.parse("$CDN/img/12345 cdn.example.com/b.jpg"))
            .containsExactly(url("$CDN/img/12345"), url(URL_B))
    }

    @ParameterizedTest
    @ValueSource(strings = [",", ";", "|", ",,"])
    fun `parse should split a file name off a URL without a space after the separator`(separator: String) {
        assertThat(ImageCellParser.parse("$URL_A${separator}IMG_002.jpg"))
            .containsExactly(url(URL_A), fileName("IMG_002.jpg", "IMG_002.jpg"))
    }

    @Test
    fun `parse should split a URL without a scheme off a URL without a space after the comma`() {
        assertThat(ImageCellParser.parse("$URL_A,cdn.example.com/b.jpg")).containsExactly(url(URL_A), url(URL_B))
    }

    @Test
    fun `parse should keep a comma after an image extension inside a URL path`() {
        val cell = "$CDN/l_logo.png,w_100/a.jpg"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @Test
    fun `parse should keep comma-separated file names inside a URL query`() {
        val cell = "$URL_A?files=b.jpg,c.jpg"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @ParameterizedTest
    @ValueSource(strings = [" ", ",", ";", "|", "\n", "\u00A0"])
    fun `parse should throw when a cell has more than 1000 separators`(separator: String) {
        assertThatThrownBy { ImageCellParser.parse(separator.repeat(1001) + "a.jpg") }
            .isInstanceOf(TooManyImageCellSeparatorsException::class.java)
            .hasMessage("Image cell has 1001 separators, more than the limit of 1000")
    }

    @Test
    fun `parse should parse a cell with exactly 1000 separators`() {
        assertThat(ImageCellParser.parse(",".repeat(1000) + "a.jpg")).containsExactly(fileName("a.jpg", "a.jpg"))
    }

    @Test
    @Timeout(2)
    fun `parse should parse a long URL with many commas in its path in linear time`() {
        val cell = "$CDN/" + "x".repeat(1_000_000) + "/" + "w_100,".repeat(1000) + "a.jpg"

        assertThat(ImageCellParser.parse(cell)).containsExactly(url(cell))
    }

    @Test
    fun `parse should trim a long run of unbalanced brackets from a file name`() {
        assertThat(ImageCellParser.parse("(".repeat(2000) + "a.jpg")).containsExactly(fileName("a.jpg", "a.jpg"))
    }

    @Test
    @Timeout(2)
    fun `parse should trim many long runs of unbalanced brackets in linear time`() {
        val cell = List(1000) { "(".repeat(1000) + "a.jpg" + "]".repeat(1000) }.joinToString(separator = ",")

        assertThat(ImageCellParser.parse(cell)).containsExactly(fileName("a.jpg", "a.jpg"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["(IMG_001.jpg)", "[IMG_001.jpg]", "<IMG_001.jpg>", "((IMG_001.jpg))", "\"(IMG_001.jpg)\""])
    fun `parse should trim matching brackets that wrap a file name`(cell: String) {
        assertThat(ImageCellParser.parse(cell)).containsExactly(fileName("IMG_001.jpg", "IMG_001.jpg"))
    }

    @Test
    fun `parse should trim a stray closing bracket before a file name`() {
        assertThat(ImageCellParser.parse(")IMG_001.jpg")).containsExactly(fileName("IMG_001.jpg", "IMG_001.jpg"))
    }

    @Test
    fun `parse should keep matching brackets that do not wrap the whole file name`() {
        assertThat(ImageCellParser.parse("(1) photo (2).jpg"))
            .containsExactly(fileName("(1) photo (2).jpg", "(1)", "photo", "(2).jpg"))
    }

    @Test
    @Timeout(2)
    fun `parse should trim many deeply nested matching brackets in linear time`() {
        val cell = List(1000) { "(".repeat(1000) + "a.jpg" + ")".repeat(1000) }.joinToString(separator = ",")

        assertThat(ImageCellParser.parse(cell)).containsExactly(fileName("a.jpg", "a.jpg"))
    }

    @Test
    fun `parse should treat upper-case image extensions as file names`() {
        assertThat(ImageCellParser.parse("IMG_001.JPG")).containsExactly(fileName("IMG_001.JPG", "IMG_001.JPG"))
    }

    @Test
    fun `parse should add https to a host and path without a scheme`() {
        assertThat(ImageCellParser.parse("cdn.example.com/a.jpg")).containsExactly(url(URL_A))
    }

    @Test
    fun `parse should drop URLs that are not http or https`() {
        assertThat(ImageCellParser.parse("ftp://cdn.example.com/a.jpg")).isEmpty()
    }

    @Test
    fun `parse should return file names without spaces as one-piece candidates`() {
        assertThat(ImageCellParser.parse("IMG_001.jpg, IMG_002.jpg"))
            .containsExactly(fileName("IMG_001.jpg", "IMG_001.jpg"), fileName("IMG_002.jpg", "IMG_002.jpg"))
    }

    @Test
    fun `parse should return a file name with spaces as its run and space-split pieces`() {
        assertThat(ImageCellParser.parse("Blue Mug Front.jpg"))
            .containsExactly(fileName("Blue Mug Front.jpg", "Blue", "Mug", "Front.jpg"))
    }

    @Test
    fun `parse should return each separated file name with spaces as its own run and pieces`() {
        assertThat(ImageCellParser.parse("Blue Mug Front.jpg; Blue Mug Back.jpg")).containsExactly(
            fileName("Blue Mug Front.jpg", "Blue", "Mug", "Front.jpg"),
            fileName("Blue Mug Back.jpg", "Blue", "Mug", "Back.jpg"),
        )
    }

    @Test
    fun `parse should keep balanced parentheses in a file name`() {
        assertThat(ImageCellParser.parse("(1) photo.jpg"))
            .containsExactly(fileName("(1) photo.jpg", "(1)", "photo.jpg"))
    }

    @Test
    fun `parse should return a URL followed by a file name in cell order`() {
        assertThat(ImageCellParser.parse("$URL_A, IMG_002.jpg"))
            .containsExactly(url(URL_A), fileName("IMG_002.jpg", "IMG_002.jpg"))
    }

    @Test
    fun `parse should drop text that is neither a URL nor an image file name`() {
        assertThat(ImageCellParser.parse("see below, $URL_A")).containsExactly(url(URL_A))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " ", "-", "N/A", "n/a", "none", "None", "#N/A", "#VALUE!", "0", "1"])
    fun `parse should drop spreadsheet placeholder values`(cell: String) {
        assertThat(ImageCellParser.parse(cell)).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["#REF!", "#NAME?", "#DIV/0!", "#NULL!", "#NUM!", "#ref!"])
    fun `parse should drop spreadsheet error values whether or not names without an extension are kept`(cell: String) {
        assertThat(ImageCellParser.parse(cell)).isEmpty()
        assertThat(ImageCellParser.parse(cell, keepNamesWithoutImageExtension = true)).isEmpty()
    }

    @Test
    fun `parse should keep a name without an image extension when names without one are kept`() {
        assertThat(ImageCellParser.parse("see Blue Mug, $URL_A", keepNamesWithoutImageExtension = true))
            .containsExactly(fileName("see Blue Mug", "see", "Blue", "Mug"), url(URL_A))
    }

    @ParameterizedTest
    @ValueSource(strings = ["-", "N/A", "#N/A", "0", "1", ".", "$URL_A."])
    fun `parse should drop placeholders and punctuation when names without an image extension are kept`(cell: String) {
        val items = ImageCellParser.parse(cell, keepNamesWithoutImageExtension = true)

        assertThat(items.filterIsInstance<ImageCellItem.FileNameCandidate>()).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "1"])
    fun `parse should return a bare digit as a candidate when it is an uploaded file name`(cell: String) {
        assertThat(ImageCellParser.parse(cell, uploadedFileNames = setOf(cell)))
            .containsExactly(fileName(cell, cell))
    }

    @Test
    fun `parse should de-duplicate repeated URLs`() {
        assertThat(ImageCellParser.parse("$URL_A, $URL_A")).containsExactly(url(URL_A))
    }

    @Test
    fun `parse should de-duplicate a URL written with and without a scheme`() {
        assertThat(ImageCellParser.parse("$URL_A, cdn.example.com/a.jpg")).containsExactly(url(URL_A))
    }

    private fun url(value: String): ImageCellItem = ImageCellItem.Url(value.toHttpUrl())

    private fun fileName(run: String, vararg pieces: String): ImageCellItem =
        ImageCellItem.FileNameCandidate(run = run, pieces = pieces.toList())
}
