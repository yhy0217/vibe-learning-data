package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.csv.columns.Column
import com.faire.csv.columns.ColumnType
import com.faire.csv.rows.IParsedRow
import com.faire.csv.rows.IRow
import com.faire.csv.rows.Row
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvError.Type.CLASSIFICATION_ERROR
import com.faire.proto.data.ProductCsvError.Type.DUPLICATE_COLUMN
import com.faire.proto.data.ProductCsvError.Type.DUPLICATE_PRODUCT
import com.faire.proto.data.ProductCsvError.Type.INVALID_CELL_FORMAT
import com.faire.proto.data.ProductCsvError.Type.INVALID_PRODUCT
import com.faire.proto.data.ProductCsvError.Type.INVALID_SHORTHAND
import com.faire.proto.data.ProductCsvError.Type.INVENTORY_IGNORED
import com.faire.proto.data.ProductCsvError.Type.MISSING_COLUMN
import com.faire.proto.data.ProductCsvError.Type.MISSING_IMAGES
import com.faire.proto.data.ProductCsvError.Type.PRODUCT_NOT_FOUND
import com.faire.proto.data.ProductCsvError.Type.UNKNOWN_COLUMN

internal object Errors {
    fun missingImagesError(rowNumber: Int): ProductCsvError =
        ProductCsvError(
            type = MISSING_IMAGES,
            rowNumber = rowNumber.toLong(),
            description = "images are missing",
        )

    fun invalidShorthandError(rowNumber: Int, column: Column): ProductCsvError =
        ProductCsvError(
            type = INVALID_SHORTHAND,
            rowNumber = rowNumber.toLong(),
            columnHeader = column.name,
            columnNumber = column.number,
            description = "invalid shorthand",
        )

    fun unmappedColumnError(column: Column): ProductCsvError =
        ProductCsvError(
            type = UNKNOWN_COLUMN,
            columnHeader = column.name,
            columnNumber = column.number,
            cellContents = column.name,
            description = "Skipping unknown column \"${column.name}\" (#${column.number})",
        )

    fun classificationError(
        rowNumber: Int,
        description: String,
    ): ProductCsvError =
        ProductCsvError(type = CLASSIFICATION_ERROR, rowNumber = rowNumber.toLong(), description = description)

    fun cellFormatError(
        row: Row,
        column: Column,
        cell: String,
        message: String,
    ): ProductCsvError = ProductCsvError(
        type = INVALID_CELL_FORMAT,
        rowNumber = row.number.toLong(),
        columnNumber = column.number,
        cellContents = cell,
        columnHeader = column.name,
        description = "column \"${column.name}\" (#${column.number}) has invalid value \"$cell\": $message",
    )

    fun duplicateColumnError(column: Column): ProductCsvError = ProductCsvError(
        type = DUPLICATE_COLUMN,
        description = "there should only be one \"${column.name}\" column",
        columnHeader = column.name,
        columnNumber = column.number,
        cellContents = column.name,
    )

    fun missingColumnError(requiredColumns: List<ColumnType>): ProductCsvError {
        val columnString = requiredColumns.joinToString { it.headerName }
        return ProductCsvError(type = MISSING_COLUMN, description = "the following columns are required: $columnString")
    }

    fun duplicateProductError(
        row: IRow,
        productName: String,
    ): ProductCsvError = ProductCsvError(
        type = DUPLICATE_PRODUCT,
        rowNumber = row.number.toLong(),
        description = "active product with name \"$productName\" already exists, skipping",
    )

    fun invalidProductError(
        row: IRow,
        message: String,
    ): ProductCsvError = ProductCsvError(
        type = INVALID_PRODUCT,
        rowNumber = row.number.toLong(),
        description = message,
    )

    fun notFoundError(row: IParsedRow<ProductRowParseData>): ProductCsvError = ProductCsvError(
        type = PRODUCT_NOT_FOUND,
        rowNumber = row.number.toLong(),
        description = "could not find product with token \"${row.data.token}\"",
    )

    fun inventoryIgnoredForPosSync(rowNumber: Int, productName: String?): ProductCsvError = ProductCsvError(
        type = INVENTORY_IGNORED,
        rowNumber = rowNumber.toLong(),
        description = "inventory for \"${productName ?: "this product"}\" was not updated because this " +
            "brand's inventory is managed by Shopify; update the quantity in Shopify and Faire will sync it",
    )
}
