@file:TagProductArea(ProductArea.CSV_IMPORT)

package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.columns.Column
import com.faire.csv.columns.ColumnType
import com.faire.csv.rows.IParsedRow
import com.faire.proto.data.ProductCsvError

internal class ProductRowGroupValidator(
    private val group: ProductRowGroup,
    private val columnMapping: ProductColumnMapping,
) {
    private val errors = mutableListOf<ProductCsvError>()

    fun validate() {
        validateShorthandColumns()
        validateNoMissingImages()
    }

    fun getErrors(): MutableList<ProductCsvError> = errors

    private fun validateShorthandColumns() {
        if (group.optionRows.isEmpty()) return
        for (shorthandColumn in getShorthandColumns()) {
            val productHasField = hasColumnValue(group.productRow, shorthandColumn)
            val optionsHaveField = group.optionRows.any { hasColumnValue(it, shorthandColumn) }
            if (productHasField && optionsHaveField) {
                recordInvalidShorthandError(shorthandColumn)
            }
        }
    }

    private fun getShorthandColumns(): List<ProductColumnType> {
        return ProductColumnType.entries.filter { it.isShorthandColumn() }
    }

    private fun validateNoMissingImages() {
        val images = group.productRow.data.images
        if (containsNonNullValuesAfterNullValues(images)) {
            recordMissingImagesError()
        }
    }

    private fun <T> containsNonNullValuesAfterNullValues(list: List<T?>): Boolean {
        val shouldBeAllNull = list.asSequence().dropWhile { it != null }
        return shouldBeAllNull.any { it != null }
    }

    private fun hasColumnValue(
        classifiedRow: IParsedRow<ProductRowParseData>,
        type: ProductColumnType,
    ): Boolean {
        return getColumnValue(classifiedRow, type) != null
    }

    private fun getColumnValue(
        classifiedRow: IParsedRow<ProductRowParseData>,
        type: ProductColumnType,
    ): Any? {
        return classifiedRow.data.getColumnValue(type)
    }

    private fun recordInvalidShorthandError(type: ColumnType) {
        val column = getCsvColumn(type)
        errors.add(
            Errors.invalidShorthandError(
                rowNumber = getProductRowNumber(),
                column = column,
            ),
        )
    }

    private fun recordMissingImagesError() {
        recordError(Errors.missingImagesError(getProductRowNumber()))
    }

    private fun getProductRowNumber(): Int = group.productRow.number

    private fun recordError(error: ProductCsvError) {
        errors.add(error)
    }

    private fun getCsvColumn(type: ColumnType): Column {
        val column = columnMapping.getSingleColumn(type)
        checkNotNull(column)
        return column
    }
}
