package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.rows.UnvalidatedRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val IDENTIFIER_ROW_NUMBER = 2

private val PRODUCT_NAME_COLUMNS: Set<ColumnIdentifier> =
    setOf(ProductColumnIdentifier.PRODUCT_NAME_ENGLISH, ProductColumnIdentifier.PRODUCT_NAME)
private val ALL_COLUMNS = listOf(
    ProductColumnIdentifier.PRODUCT_TOKEN,
    ProductColumnIdentifier.PRODUCT_NAME_ENGLISH,
    ProductColumnIdentifier.SKU,
    ProductColumnIdentifier.PRODUCT_IMAGES,
    ProductColumnIdentifier.OPTION_IMAGE,
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PhotoSheetViewReaderTest {

    @Test
    fun `read should give one product per chunk keyed by the chunk's first row`() {
        val chunks = listOf(
            listOf(row(3, name = "Mug", sku = "MUG-RED"), row(4, name = "Mug", sku = "MUG-BLUE")),
            listOf(row(5, name = "Bowl", sku = "BOWL")),
        )

        val view = read(ALL_COLUMNS, chunks)

        assertThat(view).isEqualTo(
            PhotoSheetView(
                listOf(
                    PhotoSheetProduct(
                        firstRowNumber = 3,
                        isUpdate = false,
                        name = "Mug",
                        rows = listOf(sheetRow(3, "MUG-RED"), sheetRow(4, "MUG-BLUE")),
                    ),
                    PhotoSheetProduct(
                        firstRowNumber = 5,
                        isUpdate = false,
                        name = "Bowl",
                        rows = listOf(sheetRow(5, "BOWL")),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `read should read the columns the sheet lacks as no value`() {
        val columns = listOf(ProductColumnIdentifier.PRODUCT_NAME_ENGLISH)
        val chunk = listOf(UnvalidatedRow(3, listOf(cell(0, "Mug"), cell(1, "MUG"), cell(2, "mug.jpg"))))

        val view = read(columns, listOf(chunk))

        assertThat(view.products.single()).isEqualTo(
            PhotoSheetProduct(
                firstRowNumber = 3,
                isUpdate = false,
                name = "Mug",
                rows = listOf(sheetRow(3, null)),
            ),
        )
    }

    @Test
    fun `read should keep a numeric SKU as its text and trim a padded one`() {
        val view = read(ALL_COLUMNS, listOf(listOf(row(3, sku = "12345"), row(4, sku = "  CV5000 \t"))))

        assertThat(view.products.single().rows.map { it.sku }).containsExactly("12345", "CV5000")
    }

    @Test
    fun `read should read blank cells as no value`() {
        val blankRow = row(3, token = " ", name = " ", sku = " ", images = " ", option = "")

        val view = read(ALL_COLUMNS, listOf(listOf(blankRow)))

        assertThat(view.products.single()).isEqualTo(
            PhotoSheetProduct(
                firstRowNumber = 3,
                isUpdate = false,
                name = null,
                rows = listOf(sheetRow(3, null)),
            ),
        )
    }

    @Test
    fun `read should mark a product with a Product Token on its first row as an update`() {
        val chunks = listOf(
            listOf(row(3, token = "p_123", sku = "CV5000"), row(4, sku = "CV5000-RED")),
            listOf(row(5, sku = "BOWL"), row(6, token = "p_456", sku = "BOWL-RED")),
        )

        val view = read(ALL_COLUMNS, chunks)

        assertThat(view.products.map { it.isUpdate }).containsExactly(true, false)
    }

    @Test
    fun `read should give each row its Product Images and Option Image cells as written`() {
        val chunks = listOf(
            listOf(
                row(3, sku = "MUG", images = "mug.jpg, mug-side.jpg"),
                row(4, sku = "MUG-RED", option = " mug_red.jpg "),
            ),
        )

        val view = read(ALL_COLUMNS, chunks)

        assertThat(view.products.single().rows).containsExactly(
            sheetRow(3, "MUG", listOf("mug.jpg, mug-side.jpg")),
            sheetRow(4, "MUG-RED", listOf(" mug_red.jpg ")),
        )
    }

    @Test
    fun `read should take the name from the fallback product name column`() {
        val columns = listOf(ProductColumnIdentifier.PRODUCT_NAME, ProductColumnIdentifier.SKU)
        val chunk = listOf(UnvalidatedRow(3, listOf(cell(0, "Mug"), cell(1, "MUG"))))

        val view = PhotoSheetViewReader.read(identifierRow(columns), PRODUCT_NAME_COLUMNS, listOf(chunk))

        assertThat(view.products.single().name).isEqualTo("Mug")
    }

    @Test
    fun `read should take the style from the product's first row, trimmed`() {
        val columns = listOf(ProductColumnIdentifier.SKU, ProductColumnIdentifier.STYLE_CODE)
        val chunks = listOf(
            listOf(
                UnvalidatedRow(3, listOf(cell(0, "STYLE1-BLACK"), cell(1, " STYLE1 \t"))),
                UnvalidatedRow(4, listOf(cell(0, "STYLE1-RED"), cell(1, "OTHER"))),
            ),
            listOf(UnvalidatedRow(5, listOf(cell(0, "BOWL"), cell(1, " ")))),
        )

        val view = read(columns, chunks)

        assertThat(view.products.map { it.style }).containsExactly("STYLE1", null)
    }

    @Test
    fun `read should give no style for a sheet without the style code column`() {
        val view = read(ALL_COLUMNS, listOf(listOf(row(3, sku = "STYLE1-BLACK"))))

        assertThat(view.products.single().style).isNull()
    }

    @Test
    fun `read should give each row its option values in option order, trimmed, with blanks as no value`() {
        val columns = listOf(
            ProductColumnIdentifier.SKU,
            ProductColumnIdentifier.OPTION_2_VALUE,
            ProductColumnIdentifier.OPTION_1_VALUE,
        )
        val chunk = listOf(
            UnvalidatedRow(3, listOf(cell(0, "MUG-RED-S"), cell(1, " S "), cell(2, "Red"))),
            UnvalidatedRow(4, listOf(cell(0, "MUG-BLUE"), cell(1, " "), cell(2, "Blue"))),
        )

        val view = read(columns, listOf(chunk))

        assertThat(view.products.single().rows.map { it.rowNumber to it.optionValues }).containsExactly(
            3 to listOf("Red", "S", null),
            4 to listOf("Blue", null, null),
        )
    }

    @Test
    fun `read should skip an empty chunk`() {
        val view = read(ALL_COLUMNS, listOf(listOf(), listOf(row(3, sku = "MUG"))))

        assertThat(view.products.map { it.firstRowNumber }).containsExactly(3)
    }

    private fun read(columns: List<ProductColumnIdentifier>, chunks: List<List<UnvalidatedRow>>): PhotoSheetView {
        return PhotoSheetViewReader.read(identifierRow(columns), PRODUCT_NAME_COLUMNS, chunks)
    }

    private fun identifierRow(columns: List<ProductColumnIdentifier>): UnvalidatedRow {
        return UnvalidatedRow(IDENTIFIER_ROW_NUMBER, columns.mapIndexed { index, column -> cell(index, column.value) })
    }

    private fun row(
        rowNumber: Int,
        token: String? = null,
        name: String? = null,
        sku: String? = null,
        images: String? = null,
        option: String? = null,
    ): UnvalidatedRow {
        val values = listOf(token, name, sku, images, option)
        return UnvalidatedRow(
            rowNumber,
            values.mapIndexedNotNull { index, value -> value?.let { cell(index, it) } },
        )
    }

    private fun sheetRow(rowNumber: Int, sku: String?, imageCells: List<String> = listOf()): PhotoSheetRow {
        return PhotoSheetRow(rowNumber, sku, imageCells, optionValues = listOf(null, null, null))
    }

    private fun cell(columnIndex: Int, value: String): UnvalidatedCell {
        return UnvalidatedCell(columnIndex, CellType.String, value)
    }
}
