package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.IDENTIFIER_ROW_INDEX
import com.faire.catalogs.bulk_products.service.BulkProductsSheetProductChunker
import com.faire.catalogs.bulk_products.service.UnvalidatedRowChunk
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val IDENTIFIER_ROW_NUMBER = IDENTIFIER_ROW_INDEX + 1

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsSheetProductChunkerMissingRowsTest {
    private val bulkProductsSheetProductChunker = BulkProductsSheetProductChunker(
        columnSetGeneratorProvider = BulkImportSheetTestSupport.columnSetGeneratorProvider(),
        keyColumnProvider = BulkImportSheetTestSupport.keyColumnProvider(),
    )

    @Test
    fun `chunks every product row when the rows above the identifier row are not stored in the workbook`() {
        val identifierRow = UnvalidatedRow(
            rowNumber = IDENTIFIER_ROW_NUMBER,
            cells = listOf(UnvalidatedCell(columnIndex = 0, type = CellType.String, value = PRODUCT_NAME.value)),
        )
        val productRows = listOf("Baby Yoda Blanket", "Grogu Mug", "Mandalorian Helmet").mapIndexed { index, name ->
            UnvalidatedRow(
                rowNumber = IDENTIFIER_ROW_NUMBER + 1 + index,
                cells = listOf(UnvalidatedCell(columnIndex = 0, type = CellType.String, value = name)),
            )
        }
        val sheet = UnvalidatedSheet(name = "Products", rows = listOf(identifierRow) + productRows)

        val chunks = bulkProductsSheetProductChunker.getRowChunksFromSheet(BULK_UPLOADER, sheet, identifierRow)

        assertThat(chunks.map { chunk -> chunk.rows.map { it.rowNumber } }).containsExactly(
            listOf(IDENTIFIER_ROW_NUMBER + 1),
            listOf(IDENTIFIER_ROW_NUMBER + 2),
            listOf(IDENTIFIER_ROW_NUMBER + 3),
        )
    }

    @Test
    fun `template instruction row below the identifier row is not chunked as a product`() {
        val firstProductRow = IDENTIFIER_ROW_NUMBER + 1
        val chunks = chunkProductRows(
            listOf(
                "batmanCape" to "cape",
                "batmanCape" to "cape",
                "Mandatory" to "Optional",
                "robinMask" to "mask",
                "robinMask" to "mask",
            ),
        )

        assertThat(chunks.map { it.keyDisplayName }).containsExactly("batmanCape", "robinMask")
        assertThat(chunks.map { chunk -> chunk.rows.map { it.rowNumber } }).containsExactly(
            listOf(firstProductRow, firstProductRow + 1),
            listOf(firstProductRow + 3, firstProductRow + 4),
        )
    }

    @Test
    fun `keeps a product row when only one cell matches an instruction`() {
        val chunks = chunkProductRows(listOf("Mandatory" to "A real product description"))

        assertThat(chunks.map { it.keyDisplayName }).containsExactly("Mandatory")
    }

    @Test
    fun `keeps a product row when its only filled cell matches an instruction`() {
        val chunks = chunkProductRows(listOf("Mandatory" to ""))

        assertThat(chunks.map { it.keyDisplayName }).containsExactly("Mandatory")
    }

    private fun chunkProductRows(values: List<Pair<String, String>>): List<UnvalidatedRowChunk> {
        val identifierRow = productRow(IDENTIFIER_ROW_NUMBER, PRODUCT_NAME.value, PRODUCT_DESCRIPTION.value)
        val rows = values.mapIndexed { index, (name, description) ->
            productRow(IDENTIFIER_ROW_NUMBER + 1 + index, name, description)
        }
        val sheet = UnvalidatedSheet(name = "Products", rows = listOf(identifierRow) + rows)
        return bulkProductsSheetProductChunker.getRowChunksFromSheet(BULK_UPLOADER, sheet, identifierRow)
    }

    private fun productRow(rowNumber: Int, name: String, description: String): UnvalidatedRow {
        return UnvalidatedRow(
            rowNumber = rowNumber,
            cells = listOf(
                UnvalidatedCell(columnIndex = 0, type = CellType.String, value = name),
                UnvalidatedCell(columnIndex = 1, type = CellType.String, value = description),
            ),
        )
    }
}
