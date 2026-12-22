package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BulkImportColumns
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.errors.service.toBulkImportError
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.InvalidOptionalCells
import com.faire.catalogs.bulk_products.service.SheetParser
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.result.XlsxResult
import com.faire.xlsx.rows.ReadableRow
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.ReadableSheet
import com.faire.xlsx.sheets.UnvalidatedSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductSheetParser @Inject constructor(
    private val columnSetGeneratorProvider: ColumnSetGeneratorProvider,
    private val keyColumnProvider: KeyColumnProvider,
    private val stringTranslator: StringTranslator,
) : SheetParser<ProductOrOptionData> {
    override fun validateAndParse(
        importType: ImportType,
        productSheet: UnvalidatedSheet,
        identifierRow: UnvalidatedRow,
        logger: ImportLogger,
        dropInvalidOptionalCells: Boolean,
    ): SheetParser.ParsedSheet<ProductOrOptionData> {
        val rowIterator = productSheet.rows.iterator()

        // Skip the header rows
        var row = rowIterator.next()

        while (row.rowNumber < identifierRow.rowNumber) {
            row = rowIterator.next()
        }

        val columnIdentifiers = identifierRow.cells.map { it.value as String? ?: "" }
        val columnDefinitions = columnSetGeneratorProvider.get(importType).generateForImporting(columnIdentifiers)
        val columns = BulkImportColumns(columnDefinitions)

        val validColumnIdentifiers = setOf(keyColumnProvider.get(), keyColumnProvider.getFallback())
        val keyColumnIndex = columnDefinitions.firstOrNull { it.identifier in validColumnIdentifiers }?.columnIndex

        val parsedRows = mutableListOf<ReadableRow<ProductOrOptionData>>()
        val errorRowNumbers = mutableListOf<Int>()

        for (unvalidatedRow in rowIterator) {
            val rowParseResult = parseSpreadsheetRow(
                unvalidatedRow,
                columns,
                keyColumnIndex,
                dropInvalidOptionalCells,
            )
            // Skip blank rows
            if (rowParseResult.isBlank) {
                continue
            }

            if (!rowParseResult.isError) {
                parsedRows.add(rowParseResult.row)
            } else {
                errorRowNumbers.add(unvalidatedRow.rowNumber)
                logger.logRowColumnErrors(
                    unvalidatedRow.rowNumber,
                    rowParseResult.row.key,
                    rowParseResult.errors,
                )
            }
        }

        return SheetParser.ParsedSheet(
            sheet = ReadableSheet(
                name = productSheet.name,
                rows = parsedRows,
                errorRowCount = errorRowNumbers.size,
            ),
            errorRowNumbers = errorRowNumbers,
        )
    }

    private fun parseSpreadsheetRow(
        spreadsheetRow: UnvalidatedRow,
        columns: BulkImportColumns<ProductOrOptionData>,
        keyColumnIndex: Int?,
        dropInvalidOptionalCells: Boolean,
    ): SheetParser.RowParseResult<ProductOrOptionData> {
        val parsedCells = mutableListOf<ReadableCell<ProductOrOptionData, out Any?>>()

        var allCellsAreBlank = true
        var allCellsAreErrorFree = true
        var productToken: String? = null
        var productName: String? = null
        var doesRowHaveProductNameError = false
        val errors = mutableListOf<SheetParser.ColumnError>()

        val cellsByColumnIndex = spreadsheetRow.cells.associateBy { it.columnIndex }
        val droppedIdentifiers = mutableSetOf<ColumnIdentifier>()
        for (columnDefinition in columns.primaryDefinitions) {
            val columnIndex = columnDefinition.columnIndex

            //  Cell indexes are not guaranteed to be contiguous, rows are not guaranteed to have equal number of cells
            val stringCellValue = columns.valueAt(columnIndex, cellsByColumnIndex)

            // Skip blank cells
            allCellsAreBlank = allCellsAreBlank && stringCellValue.isNullOrBlank()

            // Try to parse the cell
            val parsedCell = when (val result = SheetParser.parseCellValue(stringCellValue, columnDefinition)) {
                is XlsxResult.Success -> result.value
                is XlsxResult.Failure -> {
                    if (dropInvalidOptionalCells && InvalidOptionalCells.shouldDropOptionalCell(columnDefinition)) {
                        parsedCells.add(InvalidOptionalCells.droppedCell(columnDefinition, stringCellValue.orEmpty()))
                        droppedIdentifiers.add(columnDefinition.identifier)
                        continue
                    }
                    errors.add(
                        SheetParser.ColumnError(
                            result.error.toBulkImportError(stringTranslator),
                            columnDefinition.identifier.toString(),
                        ),
                    )
                    allCellsAreErrorFree = false
                    doesRowHaveProductNameError = doesRowHaveProductNameError || columnDefinition.identifier == PRODUCT_NAME
                    continue
                }
            }

            if (columnDefinition.identifier == PRODUCT_TOKEN) {
                productToken = parsedCell.value as String?
            }

            if (columnIndex == keyColumnIndex) {
                productName = parsedCell.value as String?
            }

            parsedCells.add(parsedCell)
        }

        MeasurementOptionalCells.removePairedSuccessCells(
            parsedCells = parsedCells,
            columnDefinitions = columns.primaryDefinitions,
            droppedIdentifiers = droppedIdentifiers,
        )

        val rowKey = if (!productToken.isNullOrBlank()) productToken else productName

        val row = ReadableRow(
            rowNumber = spreadsheetRow.rowNumber,
            cells = parsedCells,
            key = rowKey,
        )
        return SheetParser.RowParseResult(
            row = row,
            isBlank = allCellsAreBlank,
            isError = !allCellsAreErrorFree,
            errors = errors,
        )
    }
}
