package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.result.XlsxResult
import com.faire.xlsx.result.XlsxResult.Failure
import com.faire.xlsx.rows.ReadableRow
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.ReadableSheet
import com.faire.xlsx.sheets.UnvalidatedSheet
import org.jetbrains.annotations.VisibleForTesting

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

internal interface SheetParser<T> {
    fun validateAndParse(
        importType: ImportType,
        productSheet: UnvalidatedSheet,
        identifierRow: UnvalidatedRow,
        logger: ImportLogger,
        dropInvalidOptionalCells: Boolean = false,
    ): ParsedSheet<T>

    class ParsedSheet<T>(
        val sheet: ReadableSheet<T>,
        val errorRowNumbers: List<Int>,
    )

    class ColumnError(
        val error: BulkImportError,
        val columnIdentifier: String,
    )

    data class RowParseResult<T>(
        val row: ReadableRow<T>,
        val isBlank: Boolean = false,
        val isError: Boolean = false,
        val errors: List<ColumnError>,
        val isProductNameBlank: Boolean = false,
    )

    companion object {
        @VisibleForTesting
        fun <T> parseCellValue(
            cellValue: String?,
            columnDefinition: ColumnDefinition<T>,
        ): XlsxResult<ReadableCell<T, out Any?>> {
            val readResult = columnDefinition.readAndValidate(cellValue ?: "")
            if (readResult is Failure) {
                val errorMessage = readResult.error.englishMessage
                logger.warn("Could not parse '$cellValue' for column ${columnDefinition.identifier}: '$errorMessage'")
            }

            return readResult
        }
    }
}
