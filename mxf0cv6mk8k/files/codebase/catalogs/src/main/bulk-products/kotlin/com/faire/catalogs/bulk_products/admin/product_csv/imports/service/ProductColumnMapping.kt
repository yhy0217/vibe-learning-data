@file:TagProductArea(ProductArea.CSV_IMPORT)

package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.columns.ColumnMapping
import com.faire.csv.columns.ColumnType
import com.faire.csv.rows.Row
import com.faire.proto.data.ProductCsvError

internal class ProductColumnMapping(
    columnTypes: Array<out ColumnType>,
    headerRow: Row,
) : ColumnMapping<ProductCsvError>(
    columnTypes,
    setOf(ProductColumnType.ACTIVE, ProductColumnType.NAME),
    headerRow,
) {
    override fun getUnmappedColumnErrors(): List<ProductCsvError> {
        return unmappedColumns.map { Errors.unmappedColumnError(it) }
    }

    override fun getDuplicateColumnErrors(): List<ProductCsvError> {
        return duplicateColumns.map { Errors.duplicateColumnError(it) }
    }

    override fun getMissingRequiredColumnErrors(): List<ProductCsvError> {
        return if (missingRequiredColumns.isNotEmpty()) {
            listOf(Errors.missingColumnError(missingRequiredColumns.toList()))
        } else {
            return listOf()
        }
    }
}
