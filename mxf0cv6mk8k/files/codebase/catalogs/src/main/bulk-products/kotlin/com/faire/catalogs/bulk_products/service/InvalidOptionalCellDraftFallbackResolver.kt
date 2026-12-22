package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportDraftFallback
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.InvalidOptionalCells
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InvalidOptionalCellDraftFallbackResolver @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun markAsDraftIfNeeded(productOrOptionDataRows: List<ProductOrOptionDataRow>) {
        val dataWithInvalidCells = rowsWithInvalidCells(productOrOptionDataRows).map { it.productOrOptionData }
        if (dataWithInvalidCells.isEmpty() || dataWithInvalidCells.first().existingProduct != null) return

        val shouldConvert = dataWithInvalidCells.any { data ->
            data.status != ProductOrOptionStatus.DRAFT && data.status != ProductOrOptionStatus.DELETED
        }
        if (shouldConvert) {
            BulkImportDraftFallback.markAsDraft(productOrOptionDataRows.map { it.productOrOptionData })
        }
    }

    fun logWarnings(productOrOptionDataRows: List<ProductOrOptionDataRow>, importLogger: ImportLogger) {
        val rowsWithInvalidCells = rowsWithInvalidCells(productOrOptionDataRows)
        if (rowsWithInvalidCells.isEmpty()) return

        val dataWithInvalidCells = rowsWithInvalidCells.map { it.productOrOptionData }
        val isEdit = dataWithInvalidCells.first().existingProduct != null
        for (row in rowsWithInvalidCells) {
            for (invalidCell in row.productOrOptionData.invalidOptionalCells) {
                val columnIdentifier = invalidCell.columnIdentifier
                val key = if (isEdit) {
                    InvalidOptionalCells.editNoteKey(columnIdentifier)
                } else {
                    BulkImportDraftIssueNotes.messageKey(
                        dataWithInvalidCells,
                        InvalidOptionalCells.requestedNoteKey(columnIdentifier),
                        InvalidOptionalCells.conversionNoteKey(columnIdentifier),
                    )
                }
                importLogger.logRowWarning(row, BulkImportDraftIssueNotes.invalidValueWarning(stringTranslator, key, invalidCell))
            }
        }
    }

    private fun rowsWithInvalidCells(productOrOptionDataRows: List<ProductOrOptionDataRow>): List<ProductOrOptionDataRow> {
        return productOrOptionDataRows.filter { it.productOrOptionData.invalidOptionalCells.isNotEmpty() }
    }
}
