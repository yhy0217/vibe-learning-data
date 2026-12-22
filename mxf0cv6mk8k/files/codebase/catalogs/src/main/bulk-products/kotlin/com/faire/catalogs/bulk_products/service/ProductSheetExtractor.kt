package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BlankColumnIdentifierFiller
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductSheetExtractor @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val blankColumnIdentifierFiller: BlankColumnIdentifierFiller,
) {

    fun extractIdentifierRow(
        productSheet: UnvalidatedSheet,
        importType: ImportType,
    ): ExtractionResult<UnvalidatedRow> {
        val rowIterator = productSheet.rows.iterator()

        while (rowIterator.hasNext()) {
            val identifierRow = rowIterator.next()
            if (isIdentifierRow(identifierRow)) {
                val rowsAboveIdentifierRow = productSheet.rows.takeWhile { it.rowNumber < identifierRow.rowNumber }
                return ExtractionResult.Success(
                    blankColumnIdentifierFiller.fillFromHeaders(importType, rowsAboveIdentifierRow, identifierRow),
                )
            }
        }

        val error = stringTranslator.getError("xlsx_bulk_uploader.error.missing_identifier_rows", productSheet.name)
        return ExtractionResult.Error(error)
    }

    private fun isIdentifierRow(row: UnvalidatedRow): Boolean {
        if (row.cells.isEmpty()) return false

        // If we come across a row that has a Column Identifier it is likely the identifier row
        return ProductColumnIdentifier.from(row.cells.first().value) != null
    }

    sealed interface ExtractionResult<out T> {
        class Success<T>(val value: T) : ExtractionResult<T>
        class Error(val error: BulkImportError) : ExtractionResult<Nothing>
    }
}
