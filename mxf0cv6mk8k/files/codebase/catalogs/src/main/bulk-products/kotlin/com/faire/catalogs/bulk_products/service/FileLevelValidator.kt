package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS
import com.faire.catalogs.bulk_products.TemplateInstructionRowRecognizer
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.common.mapToSet
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.settings.Settings
import com.faire.xlsx.columns.SpreadSheetUtils
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Surfaces sheet-wide problems before the bulk import job starts processing individual products.
 */
@Singleton
internal class FileLevelValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val keyColumnProvider: KeyColumnProvider,
    private val columnSetGeneratorProvider: ColumnSetGeneratorProvider,
) {
    fun validate(
        importType: ImportType,
        productSheet: UnvalidatedSheet,
        identifierRow: UnvalidatedRow,
    ): ValidateResult {
        val rowIterator = productSheet.rows.iterator()

        // Skip the header rows
        var row = rowIterator.next()

        while (row.rowNumber < identifierRow.rowNumber) {
            row = rowIterator.next()
        }

        // validate the sheet columns checking
        val (columnsValidationResult, keyColumnIndex) = validateColumns(importType, productSheet, identifierRow)
        if (columnsValidationResult is ValidateResult.Error) {
            return columnsValidationResult
        }

        val reservedColumnIndices = ReservedColumnResolver.reservedColumnIndices(identifierRow)
        var numRows = 0
        var numRowsWithMissingKey = 0
        var firstRowNumberWithMissingKey = 0
        val maxNumContiguousRowsWithMissingKey = settings.get(BRAND_BULK_PRODUCTS_MAX_BLANK_PRODUCT_NAME_ROWS)

        for (unvalidatedRow in rowIterator) {
            // ignore rows which are completely blank
            if (ReservedColumnResolver.isBlankOutsideReservedColumns(unvalidatedRow, reservedColumnIndices)) continue

            // The chunker skips displaced instructions, so counting them here could let an empty import pass.
            if (TemplateInstructionRowRecognizer.isInstructionRow(unvalidatedRow, reservedColumnIndices)) continue

            numRows++
            if (isKeyColumnBlank(unvalidatedRow, keyColumnIndex)) {
                if (numRowsWithMissingKey == 0) {
                    firstRowNumberWithMissingKey = unvalidatedRow.rowNumber
                }
                numRowsWithMissingKey++
            } else {
                firstRowNumberWithMissingKey = 0
                numRowsWithMissingKey = 0
            }

            // If we reach a chunk of rows with missing keys, and the size crosses the threshold, then we should stop
            // processing the file as it is likely the rest of the file should be ignored anyways.
            if (numRowsWithMissingKey > maxNumContiguousRowsWithMissingKey) {
                numRows -= numRowsWithMissingKey
                break
            }
        }

        val productSheetToReturn: UnvalidatedSheet
        val fileTruncationWarning: FileTruncationWarning?
        if (numRowsWithMissingKey > maxNumContiguousRowsWithMissingKey) {
            productSheetToReturn = productSheet.copy(
                rows = productSheet.rows.takeWhile { it.rowNumber < firstRowNumberWithMissingKey },
            )
            fileTruncationWarning = FileTruncationWarning(
                rowNumber = firstRowNumberWithMissingKey,
                error = stringTranslator.getError(
                    "xlsx_bulk_uploader.warning.truncated_file",
                    mapOf(
                        "rowNumber" to firstRowNumberWithMissingKey,
                        "maxBlankRows" to maxNumContiguousRowsWithMissingKey,
                    ),
                ),
            )
        } else {
            productSheetToReturn = productSheet
            fileTruncationWarning = null
        }

        // check that the sheet is not empty
        return if (numRows <= 0) {
            ValidateResult.Error(
                stringTranslator.getError("xlsx_bulk_uploader.error.no_valid_product_rows"),
                fileTruncationWarning,
            )
        } else {
            ValidateResult.Success(productSheetToReturn, fileTruncationWarning)
        }
    }

    fun validateColumns(
        importType: ImportType,
        productSheet: UnvalidatedSheet,
        identifierRow: UnvalidatedRow,
    ): Pair<ValidateResult, Int> {
        // check if there are any columns we do not identify
        val columnIdentifiers = identifierRow.cells.map { it.value }
        val columnSetGenerator = columnSetGeneratorProvider.get(importType)
        val columnDefinitions = columnSetGenerator.generateForImporting(columnIdentifiers)
        val identifiedColumnIdentifiers = columnDefinitions.mapToSet { it.identifier.value }

        val unidentifiedColumnNumbers = ReservedColumnResolver.unidentifiedColumnPositions(columnIdentifiers, identifiedColumnIdentifiers)

        if (unidentifiedColumnNumbers.isNotEmpty()) {
            val unidentifiedColumnNumbersString = unidentifiedColumnNumbers.joinToString(", ") { columnNumber ->
                SpreadSheetUtils.getColumnNameForIndex(columnNumber)
            }
            val error = stringTranslator.getError(
                "xlsx_bulk_uploader.error.unidentified_columns",
                unidentifiedColumnNumbersString,
            )
            return ValidateResult.Error(error) to -1
        }

        // check that the column that will be used for chunking is present
        val keyColumnIdentifier = keyColumnProvider.get()
        val fallbackKeyColumnIdentifier = keyColumnProvider.getFallback()
        val validColumnIdentifiers = setOf(keyColumnIdentifier, fallbackKeyColumnIdentifier)
        val keyColumnIndex = columnDefinitions.firstOrNull { it.identifier in validColumnIdentifiers }?.columnIndex
        if (keyColumnIndex == null) {
            val keyColumnHeader = columnSetGenerator.generateForImporting(listOf(keyColumnIdentifier.value)).single().displayName
            val error = stringTranslator.getError("xlsx_bulk_uploader.error.missing_key_column", keyColumnHeader)
            return ValidateResult.Error(error) to -1
        }

        return ValidateResult.Success(productSheet, null) to keyColumnIndex
    }

    private fun isKeyColumnBlank(unvalidatedRow: UnvalidatedRow, keyColumnIndex: Int): Boolean {
        // cell for a particular column might not exist if it is left blank
        val keyCell = unvalidatedRow.cells.firstOrNull { it.columnIndex == keyColumnIndex }
        return keyCell == null || keyCell.value.isBlank()
    }

    sealed class ValidateResult(val warning: FileTruncationWarning?) {
        class Success(val productSheet: UnvalidatedSheet, warning: FileTruncationWarning?) : ValidateResult(warning)
        class Error(val error: BulkImportError, warning: FileTruncationWarning? = null) : ValidateResult(warning)
    }

    class FileTruncationWarning(val rowNumber: Int, val error: BulkImportError)
}
