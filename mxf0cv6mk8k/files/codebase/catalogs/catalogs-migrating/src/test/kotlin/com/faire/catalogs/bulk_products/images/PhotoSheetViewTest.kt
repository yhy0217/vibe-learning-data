package com.faire.catalogs.bulk_products.images

import com.faire.common.ContentDigest
import com.faire.common.DigestVersion
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.ThrowingSupplier
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration

private const val URL = "https://cdn.example.com/a.jpg"
private const val TOO_MANY_SEPARATORS = 1001
private const val LARGE_SHEET_SIZE = 20_000
private const val QUADRATIC_BLOW_UP_SECONDS = 20L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoSheetViewTest {

    @Test
    fun `explicit keys should hold a key a cell names exactly and leave out keys no cell names`() {
        val keys = explicitKeys(listOf("cv5000.jpg"), setOf("cv5000.jpg", "unnamed.jpg"))

        assertThat(keys).containsExactly("cv5000.jpg")
    }

    @Test
    fun `explicit keys should hold every key a cell without an extension names`() {
        val keys = explicitKeys(listOf("CV5000"), setOf("cv5000.jpg", "cv5000.png", "unnamed.jpg"))

        assertThat(keys).containsExactlyInAnyOrder("cv5000.jpg", "cv5000.png")
    }

    @Test
    fun `explicit keys should hold a key whose name matches a cell once both extensions are dropped`() {
        val keys = explicitKeys(listOf("Cv5000.PNG"), setOf("cv5000.jpg", "unnamed.jpg"))

        assertThat(keys).containsExactly("cv5000.jpg")
    }

    @ParameterizedTest
    @ValueSource(strings = ["other.jpg, CV5000.jpg", "CV5000.jpg other.jpg", "CV5000.jpg;other.jpg"])
    fun `explicit keys should hold every key a joined cell names`(cell: String) {
        val keys = explicitKeys(listOf(cell), setOf("cv5000.jpg", "other.jpg", "unnamed.jpg"))

        assertThat(keys).containsExactlyInAnyOrder("cv5000.jpg", "other.jpg")
    }

    @Test
    fun `explicit keys should hold the key of a file name with spaces`() {
        val keys = explicitKeys(listOf("Blue Mug.jpg"), setOf("blue_mug.jpg", "unnamed.jpg"))

        assertThat(keys).containsExactly("blue_mug.jpg")
    }

    @Test
    fun `explicit keys should hold the MD5 hex of a URL cell`() {
        val urlKey = ContentDigest.hex(URL, DigestVersion.MD5)

        val keys = explicitKeys(listOf(URL), setOf(urlKey, "a.jpg"))

        assertThat(keys).containsExactly(urlKey)
    }

    @Test
    fun `explicit keys should hold the pieces and whole text of a cell with too many separators to split`() {
        val cell = "${";".repeat(TOO_MANY_SEPARATORS)} a.jpg"
        val wholeCellKey = cell.replace(' ', '_')

        val keys = explicitKeys(listOf(cell), setOf("a.jpg", wholeCellKey, "unnamed.jpg"))

        assertThat(keys).containsExactlyInAnyOrder("a.jpg", wholeCellKey)
    }

    @Test
    fun `explicit keys should read cells of every row of every product`() {
        val sheetView = PhotoSheetView(
            listOf(
                product(listOf(row(listOf("a.jpg")), row(listOf("b.jpg")))),
                product(listOf(row(listOf("", "c.jpg")))),
            ),
        )

        val listing = setOf("a.jpg", "b.jpg", "c.jpg", "d.jpg")

        val keys = ExplicitPhotoKeys.of(sheetView, listing, UploadedImageFileNames(listing))

        assertThat(keys).containsExactlyInAnyOrder("a.jpg", "b.jpg", "c.jpg")
    }

    @Test
    fun `explicit keys should finish a large sheet well within a timeout only per-cell normalization reaches`() {
        val listing = (1..LARGE_SHEET_SIZE).mapToSet { "photo_$it.jpg" }
        val sheetView = PhotoSheetView(
            (1..LARGE_SHEET_SIZE).map { product(listOf(row(listOf("Photo $it.jpg")))) },
        )

        val keys = Assertions.assertTimeout(
            Duration.ofSeconds(QUADRATIC_BLOW_UP_SECONDS),
            ThrowingSupplier { ExplicitPhotoKeys.of(sheetView, listing, UploadedImageFileNames(listing)) },
        )

        assertThat(keys).isEqualTo(listing)
    }

    @Test
    fun `hasImageCells should be true when any row has a cell naming a file`() {
        val product = product(listOf(row(listOf("")), row(listOf("", "mug.jpg"))))

        assertThat(product.hasImageCells(UploadedImageFileNames(setOf()))).isTrue()
    }

    @Test
    fun `hasImageCells should be false when every cell is blank or empty`() {
        val product = product(listOf(row(listOf("", "  ")), row(listOf())))

        assertThat(product.hasImageCells(UploadedImageFileNames(setOf()))).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = ["N/A", "-", "none", "#N/A", "- N/A", "0", "1"])
    fun `hasImageCells should be false when the cells hold only placeholders`(cell: String) {
        val product = product(listOf(row(listOf(cell))))

        assertThat(product.hasImageCells(UploadedImageFileNames(setOf("mug.jpg")))).isFalse()
    }

    @Test
    fun `hasImageCells should read a bare 1 as a file name when that file was uploaded`() {
        val product = product(listOf(row(listOf("1"))))

        assertThat(product.hasImageCells(UploadedImageFileNames(setOf("1.jpg")))).isTrue()
    }

    @Test
    fun `hasImageCells should be true for a cell with too many separators to split`() {
        val product = product(listOf(row(listOf(";".repeat(TOO_MANY_SEPARATORS)))))

        assertThat(product.hasImageCells(UploadedImageFileNames(setOf()))).isTrue()
    }

    private fun explicitKeys(cells: List<String>, listing: Set<String>): Set<String> {
        val sheetView = PhotoSheetView(listOf(product(listOf(row(cells)))))
        return ExplicitPhotoKeys.of(sheetView, listing, UploadedImageFileNames(listing))
    }

    private fun product(rows: List<PhotoSheetRow>): PhotoSheetProduct {
        return PhotoSheetProduct(firstRowNumber = 1, isUpdate = false, name = "Product", rows = rows)
    }

    private fun row(imageCells: List<String>): PhotoSheetRow = PhotoSheetRow(1, sku = null, imageCells = imageCells)
}
