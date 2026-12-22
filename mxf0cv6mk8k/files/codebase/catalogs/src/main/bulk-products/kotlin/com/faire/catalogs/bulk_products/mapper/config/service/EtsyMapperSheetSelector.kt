package com.faire.catalogs.bulk_products.mapper.config.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.mapper.config.MapperSheetSelector
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet

/**
 * Custom selector for Etsy sheets that adds a special tracking column to the header row.
 *
 * This selector extends the standard MapperSheetSelector to add the ORIGINAL_ROW_ID_COLUMN
 * to the header row, ensuring that this column is properly recognized by the mapper.
 */
@TagProductArea(ProductArea.CSV_IMPORT)
internal class EtsyMapperSheetSelector : MapperSheetSelector() {

    override fun headerRow(sheet: UnvalidatedSheet): UnvalidatedRow {
        val baseHeaderRow = if (sheet.rows.isNotEmpty()) {
            sheet.rows.first()
        } else {
            UnvalidatedRow(rowNumber = 1, cells = listOf())
        }

        // Skip adding the column if it already exists in the header
        if (baseHeaderRow.cells.any { it.value == ORIGINAL_ROW_ID_COLUMN }) {
            return baseHeaderRow
        }

        // Add the ORIGINAL_ROW_ID_COLUMN to the header row
        val newColumnIndex = baseHeaderRow.cells.maxByOrNull { it.columnIndex }?.columnIndex?.plus(1) ?: 1
        val originalRowIdCell = UnvalidatedCell(
            columnIndex = newColumnIndex,
            value = ORIGINAL_ROW_ID_COLUMN,
            type = CellType.String,
        )

        return UnvalidatedRow(
            rowNumber = baseHeaderRow.rowNumber,
            cells = baseHeaderRow.cells + originalRowIdCell,
            key = baseHeaderRow.key,
        )
    }

    companion object {
        /**
         * Special column name for tracking which rows originated from the same original row.
         * This is used by transformations to apply consistent suffixes to related products.
         */
        const val ORIGINAL_ROW_ID_COLUMN = "ORIGINAL_ROW_ID"
    }
}
