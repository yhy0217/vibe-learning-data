package com.faire.catalogs.bulk_products.collection_bulk_add_products.service

import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.BulkUploaderSheetNames
import com.faire.catalogs.bulk_products.service.InstructionsRowHeightCalculator
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.EditableStringColumn
import com.faire.xlsx.columns.ReadOnlyStringColumn
import com.faire.xlsx.rows.WritableRow
import com.faire.xlsx.sheets.SheetConfiguration
import com.faire.xlsx.sheets.WritableSheet
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val INSTRUCTIONS_COLUMN_WIDTH = 100
private const val SKU_COLUMN_WIDTH = 25
private const val PRODUCT_NAME_COLUMN_WIDTH = 50
private const val TEMPLATE_SHEET_KEY = "product_based_collections.bulk_add_products_export.sheets.template"

/**
 * Builds the sheets and columns shared by the workbooks for bulk adding products to a product-based collection: the
 * Instructions sheet, the SKU and Product name columns, the header and hidden column identifier rows, and the empty
 * Template sheet the brand fills in and uploads. The Template sheet has a hidden row of
 * [CollectionBulkAddProductsColumnIdentifier] values under its localized headers, so uploads are read whatever the
 * header language.
 */
@Singleton
internal class CollectionBulkAddSheetBuilder @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings,
    private val sheetNames: BulkUploaderSheetNames,
) {
    /** Names the Template sheet in the brand's catalog [localeKey], the same way as the bulk upload Products sheet. */
    fun templateSheetName(localeKey: LocaleKey): String =
        bulkUploaderLocalizedStrings.getTabName(stringTranslator.get(localeKey, TEMPLATE_SHEET_KEY), localeKey)

    fun instructionsSheet(stepKeys: List<String>, sheetNamesByPlaceholder: Map<String, String>): WritableSheet {
        val column = ReadOnlyStringColumn<Unit>(
            columnIndex = 0,
            displayName = "",
            identifier = CollectionBulkAddProductsColumnIdentifier.INSTRUCTIONS,
            width = INSTRUCTIONS_COLUMN_WIDTH,
            writeFunction = { null },
        )
        val builder = WritableSheet.Builder()
        for (key in stepKeys) {
            val text = stringTranslator.get(key, sheetNamesByPlaceholder)
            builder.addCellAsRow(
                cell = builder.createPlainTextCell(columnIndex = column.columnIndex, text = text),
                heightInPoints = InstructionsRowHeightCalculator.heightInPoints(text, INSTRUCTIONS_COLUMN_WIDTH),
            )
        }
        return builder.buildSheet(
            name = sheetNames.instructions(),
            configuration = SheetConfiguration(
                numHeaderRows = 0,
                columnDefinitions = listOf(column),
                makeAllStringCellsReadOnly = true,
            ),
        )
    }

    fun templateSheet(name: String): WritableSheet {
        val columns = listOf(skuColumn<Unit>(writeFunction = null), productNameColumn<Unit>(writeFunction = null))
        return WritableSheet(
            name = name,
            rows = listOf(
                headerRow(columns),
                identifierRow(columns),
            ),
            configuration = SheetConfiguration(
                numHeaderRows = 2,
                columnDefinitions = columns,
                hiddenRowIndices = listOf(COLUMN_IDENTIFIER_ROW_INDEX),
                lockSheet = false,
            ),
        )
    }

    fun <T> headerRow(columns: List<ColumnDefinition<T>>): WritableRow =
        WritableRow(rowNumber = 1, cells = columns.map { it.writeHeader() })

    fun <T> identifierRow(columns: List<ColumnDefinition<T>>): WritableRow =
        WritableRow(rowNumber = COLUMN_IDENTIFIER_ROW_INDEX + 1, cells = columns.map { it.writeIdentifier() })

    fun <T> skuColumn(writeFunction: ((T) -> String?)?): EditableStringColumn<T> {
        return EditableStringColumn(
            columnIndex = 0,
            displayName = stringTranslator.get("xlsx_bulk_uploader.sku_header"),
            identifier = CollectionBulkAddProductsColumnIdentifier.SKU,
            width = SKU_COLUMN_WIDTH,
            decorator = {},
            writeFunction = writeFunction,
            stringTranslator = stringTranslator,
        )
    }

    fun <T> productNameColumn(writeFunction: ((T) -> String?)?): EditableStringColumn<T> {
        return EditableStringColumn(
            columnIndex = 1,
            displayName = stringTranslator.get("product_based_collections.bulk_add_products_export.columns.product_name_header"),
            identifier = CollectionBulkAddProductsColumnIdentifier.PRODUCT_NAME,
            width = PRODUCT_NAME_COLUMN_WIDTH,
            decorator = {},
            writeFunction = writeFunction,
            stringTranslator = stringTranslator,
        )
    }

    companion object {
        const val COLUMN_IDENTIFIER_ROW_INDEX = 1
    }
}
