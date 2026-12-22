package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.rows.UnvalidatedRow

private val OPTION_VALUE_COLUMNS = listOf(
    ProductColumnIdentifier.OPTION_1_VALUE,
    ProductColumnIdentifier.OPTION_2_VALUE,
    ProductColumnIdentifier.OPTION_3_VALUE,
)

/**
 * Builds the [PhotoSheetView] both bulk uploaders hand the photo resolver, from the raw rows they split into product
 * jobs, so a photo is decided against the same products the jobs import. A column the sheet lacks reads as no value.
 */
object PhotoSheetViewReader {
    /**
     * [productNameColumns] are the columns the caller keys its chunks by, and [productChunks] are the rows of each
     * product job in the order the caller splits them.
     */
    fun read(
        identifierRow: UnvalidatedRow,
        productNameColumns: Set<ColumnIdentifier>,
        productChunks: List<List<UnvalidatedRow>>,
    ): PhotoSheetView {
        val columns = PhotoSheetColumns(identifierRow, productNameColumns)
        return PhotoSheetView(productChunks.mapNotNull(columns::productOf))
    }
}

private class PhotoSheetColumns(identifierRow: UnvalidatedRow, productNameColumns: Set<ColumnIdentifier>) {
    private val productNameValues = productNameColumns.mapTo(mutableSetOf()) { it.value }
    private val productTokenIndex = indexOf(identifierRow) { it == ProductColumnIdentifier.PRODUCT_TOKEN.value }
    private val productNameIndex = indexOf(identifierRow) { it in productNameValues }
    private val skuIndex = indexOf(identifierRow) { it == ProductColumnIdentifier.SKU.value }
    private val productImagesIndex = indexOf(identifierRow) { it == ProductColumnIdentifier.PRODUCT_IMAGES.value }
    private val optionImageIndex = indexOf(identifierRow) { it == ProductColumnIdentifier.OPTION_IMAGE.value }
    private val styleCodeIndex = indexOf(identifierRow) { it == ProductColumnIdentifier.STYLE_CODE.value }
    private val optionValueIndexes = OPTION_VALUE_COLUMNS.map { column -> indexOf(identifierRow) { it == column.value } }

    /**
     * A product with a Product Token on its first row is an update, as the job reads it. The style is read from the
     * first row too, because a mapper writes one style per product and the job keys the product by that row.
     */
    fun productOf(rows: List<UnvalidatedRow>): PhotoSheetProduct? {
        val firstRow = rows.firstOrNull() ?: return null

        return PhotoSheetProduct(
            firstRowNumber = firstRow.rowNumber,
            isUpdate = valueAt(firstRow, productTokenIndex) != null,
            name = valueAt(firstRow, productNameIndex)?.trim(),
            rows = rows.map { row ->
                PhotoSheetRow(
                    rowNumber = row.rowNumber,
                    sku = valueAt(row, skuIndex)?.trim(),
                    imageCells = listOfNotNull(valueAt(row, productImagesIndex), valueAt(row, optionImageIndex)),
                    optionValues = optionValueIndexes.map { valueAt(row, it)?.trim() },
                )
            },
            style = valueAt(firstRow, styleCodeIndex)?.trim(),
        )
    }
}

private fun indexOf(identifierRow: UnvalidatedRow, matches: (String) -> Boolean): Int? {
    return identifierRow.cells.firstOrNull { matches(it.value) }?.columnIndex
}

private fun valueAt(row: UnvalidatedRow, columnIndex: Int?): String? {
    if (columnIndex == null) return null

    return row.cells.firstOrNull { it.columnIndex == columnIndex }?.value?.takeIf { it.isNotBlank() }
}
