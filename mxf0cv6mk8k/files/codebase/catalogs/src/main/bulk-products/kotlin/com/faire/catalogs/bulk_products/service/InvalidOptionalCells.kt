package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CLEAN_PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.FULFILLMENT_BARCODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GTIN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MXN_TESTER_PRICE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARGET_CUSTOMER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARIFF_CODE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_TESTER_PRICE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.CONVERSION_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.CONVERSION_VALUE_TOO_LONG
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.EDIT_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.EDIT_VALUE_TOO_LONG
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.REQUESTED_INVALID_VALUE
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes.REQUESTED_VALUE_TOO_LONG
import com.faire.catalogs.bulk_products.service.MeasurementOptionalCells
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.proto.data.BulkProductImportIssue.Code
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_INVALID_VALUE
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_VALUE_TOO_LONG
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier

internal data class InvalidOptionalCell(
    val columnIdentifier: ColumnIdentifier,
    val columnDisplayName: String,
    val value: String,
)

internal object InvalidOptionalCells {
    private val TESTER_PRICE_FIELDS = mapOf(
        USD_TESTER_PRICE to ProductOrOptionData::testerPrice,
        CAD_TESTER_PRICE to ProductOrOptionData::canadianTesterPrice,
        GBP_TESTER_PRICE to ProductOrOptionData::ukTesterPrice,
        EUR_TESTER_PRICE to ProductOrOptionData::euTesterPrice,
        AUD_TESTER_PRICE to ProductOrOptionData::australianTesterPrice,
        MXN_TESTER_PRICE to ProductOrOptionData::mexicanTesterPrice,
    )

    private val DROPPABLE_COLUMNS: Set<ColumnIdentifier> = setOf(
        PRODUCT_TYPE,
        CLEAN_PRODUCT_TYPE,
        TARGET_CUSTOMER,
        MADE_IN_COUNTRY,
        STATUS_V2,
        OPTION_STATUS,
        SKU,
        GTIN,
        FULFILLMENT_BARCODE,
        TARIFF_CODE,
        USD_PRICE_WHOLESALE,
        USD_PRICE_RETAIL,
        CAD_PRICE_WHOLESALE,
        CAD_PRICE_RETAIL,
        GBP_PRICE_WHOLESALE,
        GBP_PRICE_RETAIL,
        EUR_PRICE_WHOLESALE,
        EUR_PRICE_RETAIL,
        AUD_PRICE_WHOLESALE,
        AUD_PRICE_RETAIL,
        MXN_PRICE_WHOLESALE,
        MXN_PRICE_RETAIL,
    ) + TESTER_PRICE_FIELDS.keys

    /**
     * Tester prices are shared by all options, so a dropped cell can inherit an agreed price
     * from the other rows in the same currency. Leave disagreements for normal validation.
     * On edits the row converter has already retained the stored value for the dropped cell.
     */
    fun reconcileNewProductTesterPrices(rows: List<ProductOrOptionData>) {
        if (rows.first().existingProduct != null || rows.none { it.invalidOptionalCells.isNotEmpty() }) return

        for ((identifier, field) in TESTER_PRICE_FIELDS) {
            val (droppedRows, otherRows) = rows.partition { row ->
                row.invalidOptionalCells.any { it.columnIdentifier == identifier }
            }
            if (droppedRows.isEmpty()) continue

            val siblingValue = otherRows.asSequence().map { field.get(it) }.distinct().singleOrNull() ?: continue
            for (row in droppedRows) {
                field.set(row, siblingValue)
            }
        }
    }

    private val VALUE_TOO_LONG_COLUMNS: Set<ColumnIdentifier> = setOf(SKU, FULFILLMENT_BARCODE)

    fun issueCode(columnIdentifier: ColumnIdentifier): Code {
        return if (columnIdentifier in VALUE_TOO_LONG_COLUMNS) DRAFT_VALUE_TOO_LONG else DRAFT_INVALID_VALUE
    }

    fun conversionNoteKey(columnIdentifier: ColumnIdentifier): String {
        return if (columnIdentifier in VALUE_TOO_LONG_COLUMNS) CONVERSION_VALUE_TOO_LONG else CONVERSION_INVALID_VALUE
    }

    fun requestedNoteKey(columnIdentifier: ColumnIdentifier): String {
        return if (columnIdentifier in VALUE_TOO_LONG_COLUMNS) REQUESTED_VALUE_TOO_LONG else REQUESTED_INVALID_VALUE
    }

    fun editNoteKey(columnIdentifier: ColumnIdentifier): String {
        return if (columnIdentifier in VALUE_TOO_LONG_COLUMNS) EDIT_VALUE_TOO_LONG else EDIT_INVALID_VALUE
    }

    fun shouldDropOptionalCell(columnDefinition: ColumnDefinition<ProductOrOptionData>): Boolean {
        return columnDefinition.identifier in DROPPABLE_COLUMNS ||
            columnDefinition is EditableProductAttributeColumn ||
            DateOptionalCells.isDroppable(columnDefinition.identifier) ||
            FlagsOptionalCells.isDroppable(columnDefinition.identifier) ||
            InventoryOptionalCells.isDroppable(columnDefinition.identifier) ||
            TaxOptionalCells.isDroppable(columnDefinition.identifier) ||
            MeasurementOptionalCells.isDroppable(columnDefinition.identifier)
    }

    fun droppedCell(
        columnDefinition: ColumnDefinition<ProductOrOptionData>,
        cellValue: String,
    ): ReadableCell<ProductOrOptionData, String> {
        val invalidCell = InvalidOptionalCell(
            columnIdentifier = columnDefinition.identifier,
            columnDisplayName = columnDefinition.displayName,
            value = cellValue,
        )
        return ReadableCell(columnDefinition.columnIndex, CellType.String, cellValue) { entity, _ ->
            entity.apply { invalidOptionalCells = invalidOptionalCells + invalidCell }
        }
    }
}
