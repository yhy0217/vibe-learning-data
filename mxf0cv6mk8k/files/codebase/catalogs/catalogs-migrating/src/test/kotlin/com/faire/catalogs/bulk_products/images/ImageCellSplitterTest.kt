package com.faire.catalogs.bulk_products.images

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val CDN = "https://cdn.example.com"
private const val URL_A = "$CDN/a.jpg"
private const val URL_B = "$CDN/b.jpg"
private const val CLOUDINARY_URL_A = "https://img.example.com/upload/w_100,h_100,c_fill/a.jpg"
private const val CLOUDINARY_URL_B = "https://img.example.com/upload/w_100,h_100,c_fill/b.jpg"
private const val EXTENSIONLESS_URL = "https://drive.google.com/file/d/abc/view"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageCellSplitterTest {

    @Test
    fun `split should return a single URL`() {
        assertThat(split(URL_A)).containsExactly(URL_A)
    }

    @ParameterizedTest
    @ValueSource(strings = [",", ", ", ";", " | ", "\n", "\r\n", " ", "\u00A0", "\t"])
    fun `split should split two URLs on a separator`(separator: String) {
        assertThat(split("$URL_A$separator$URL_B")).containsExactly(URL_A, URL_B)
    }

    @Test
    fun `split should keep commas inside a URL path`() {
        assertThat(split(CLOUDINARY_URL_A)).containsExactly(CLOUDINARY_URL_A)
    }

    @Test
    fun `split should split URLs with commas inside their paths`() {
        assertThat(split("$CLOUDINARY_URL_A,$CLOUDINARY_URL_B")).containsExactly(CLOUDINARY_URL_A, CLOUDINARY_URL_B)
    }

    @Test
    fun `split should keep a URL query with commas`() {
        val cell = "$URL_A?v=3&crop=10,20,30,40"

        assertThat(split(cell)).containsExactly(cell)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://wsrv.nl/?url=$URL_A&w=800",
            "https://proxy.example.com/$URL_A",
            "https://www.dropbox.com/scl/fi/abc123/a.jpg?rlkey=xyz&dl=0",
            "$CDN/photo_(1).jpg",
        ],
    )
    fun `split should keep a URL whole`(cell: String) {
        assertThat(split(cell)).containsExactly(cell)
    }

    @ParameterizedTest
    @ValueSource(strings = ["$URL_A.", "($URL_A)"])
    fun `split should drop a trailing period or wrapping parentheses around a URL`(cell: String) {
        assertThat(split(cell)).containsExactly(URL_A)
    }

    @Test
    fun `split should drop quotes around URLs`() {
        assertThat(split("\"$URL_A\", \"$URL_B\"")).containsExactly(URL_A, URL_B)
    }

    @Test
    fun `split should drop empty items between and after URLs`() {
        assertThat(split("$URL_A,,$URL_B;")).containsExactly(URL_A, URL_B)
    }

    @Test
    fun `split should encode a space in a URL path`() {
        assertThat(split("$CDN/my photo.jpg")).containsExactly("$CDN/my%20photo.jpg")
    }

    @Test
    fun `split should add https to a host and path without a scheme`() {
        assertThat(split("cdn.example.com/a.jpg")).containsExactly(URL_A)
    }

    @Test
    fun `split should read a link without a scheme followed by a space as a file name`() {
        assertThat(split("cdn.example.com/a.jpg b.jpg")).containsExactly("cdn.example.com/a.jpg", "b.jpg")
    }

    @Test
    fun `split should split file names on a comma`() {
        assertThat(split("IMG_001.jpg, IMG_002.jpg", setOf("img_001.jpg", "img_002.jpg")))
            .containsExactly("IMG_001.jpg", "IMG_002.jpg")
    }

    @Test
    fun `split should keep an uploaded file name with spaces whole`() {
        assertThat(split("Blue Mug Front.jpg", setOf("blue_mug_front.jpg"))).containsExactly("Blue Mug Front.jpg")
    }

    @Test
    fun `split should split uploaded file names with spaces on a semicolon`() {
        val uploadedFileNames = setOf("blue_mug_front.jpg", "blue_mug_back.jpg")

        assertThat(split("Blue Mug Front.jpg; Blue Mug Back.jpg", uploadedFileNames))
            .containsExactly("Blue Mug Front.jpg", "Blue Mug Back.jpg")
    }

    @Test
    fun `split should return a URL and a file name in cell order`() {
        assertThat(split("$URL_A, IMG_002.jpg", setOf("img_002.jpg"))).containsExactly(URL_A, "IMG_002.jpg")
    }

    @Test
    fun `split should join the pieces of a file name with spaces when the joined name was uploaded`() {
        assertThat(split("Blue Mug.jpg", setOf("blue_mug.jpg"))).containsExactly("Blue Mug.jpg")
    }

    @Test
    fun `split should keep the pieces of a file name with spaces separate when nothing was uploaded`() {
        assertThat(split("Blue Mug.jpg")).containsExactly("Blue", "Mug.jpg")
    }

    @Test
    fun `split should keep a file name without an extension when its file was uploaded`() {
        assertThat(split("IMG_001", setOf("img_001.jpg"))).containsExactly("IMG_001")
    }

    @Test
    fun `split should keep a file name without an extension when nothing was uploaded`() {
        assertThat(split("IMG_001")).containsExactly("IMG_001")
    }

    @Test
    fun `split should keep words that are not file names when nothing was uploaded`() {
        assertThat(split("see attached")).containsExactly("see", "attached")
    }

    @Test
    fun `split should keep a file name with an extension the parser does not know`() {
        assertThat(split("a.jfif")).containsExactly("a.jfif")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "-", "N/A", "none", "0", "1", "#N/A", "#REF!", "#NAME?", "#DIV/0!", "#NULL!", "#NUM!"])
    fun `split should drop spreadsheet placeholder values`(cell: String) {
        assertThat(split(cell)).isEmpty()
    }

    @ParameterizedTest
    @ValueSource(strings = ["0", "1"])
    fun `split should keep a bare digit when a file with that name was uploaded`(cell: String) {
        assertThat(split(cell, setOf("$cell.jpg"))).containsExactly(cell)
    }

    @Test
    fun `split should return a URL and a joined file name after it`() {
        assertThat(split("$URL_A, Blue Mug.jpg", setOf("blue_mug.jpg"))).containsExactly(URL_A, "Blue Mug.jpg")
    }

    @Test
    fun `split should keep a URL untouched while its neighbouring file names are resolved per run`() {
        assertThat(split("$URL_A Blue Mug.jpg, red cup.jpg", setOf("blue_mug.jpg", "red.jpg", "cup.jpg")))
            .containsExactly(URL_A, "Blue Mug.jpg", "red", "cup.jpg")
    }

    @ParameterizedTest
    @ValueSource(strings = [",", ";", "|", "\n", "\t"])
    fun `split should split runs on a separator before they are resolved`(separator: String) {
        assertThat(split("Blue Mug.jpg${separator}Red Cup.jpg", setOf("blue_mug.jpg", "red_cup.jpg")))
            .containsExactly("Blue Mug.jpg", "Red Cup.jpg")
    }

    @Test
    fun `split should return a name repeated within one run once`() {
        assertThat(split("a.jpg a.jpg")).containsExactly("a.jpg")
    }

    @Test
    fun `split should return a name repeated across comma-separated runs once`() {
        assertThat(split("Blue Mug.jpg, Blue Mug.jpg Red.jpg", setOf("blue_mug.jpg")))
            .containsExactly("Blue Mug.jpg", "Red.jpg")
    }

    @ParameterizedTest
    @ValueSource(strings = ["IMG_001.jpg IMG_002.jpg", "Blue Mug Front.jpg", "  front.png   back  side.webp ", "a b"])
    fun `split should split space-separated file names on spaces when nothing was uploaded`(cell: String) {
        assertThat(split(cell)).isEqualTo(cell.split(" ").filter { it.isNotBlank() })
    }

    @Test
    fun `split should not join uploaded file names after a space to a URL without an extension`() {
        assertThat(split("$EXTENSIONLESS_URL IMG_1.jpg IMG_2.jpg", setOf("img_1.jpg", "img_2.jpg")))
            .containsExactly(EXTENSIONLESS_URL, "IMG_1.jpg", "IMG_2.jpg")
    }

    @Test
    fun `split should join file names after a space to a URL without an extension when nothing was uploaded`() {
        assertThat(split("$EXTENSIONLESS_URL IMG_1.jpg IMG_2.jpg"))
            .containsExactly("$EXTENSIONLESS_URL%20IMG_1.jpg%20IMG_2.jpg")
    }

    @Test
    fun `split should keep an uploaded file name with a dash piece whole`() {
        assertThat(split("Product - Blue.jpg", setOf("product_-_blue.jpg"))).containsExactly("Product - Blue.jpg")
    }

    @Test
    fun `split should keep an uploaded file name with a bare digit piece whole`() {
        assertThat(split("Item 1 front.jpg", setOf("item_1_front.jpg"))).containsExactly("Item 1 front.jpg")
    }

    @Test
    fun `split should drop a placeholder between space-separated file names`() {
        assertThat(split("IMG_1.jpg - IMG_2.jpg")).containsExactly("IMG_1.jpg", "IMG_2.jpg")
    }

    private fun split(cell: String, uploadedFileNames: Set<String> = setOf()): List<String> {
        return ImageCellSplitter.split(cell, uploadedFileNames)
    }
}
