package com.faire.catalogs.bulk_products.n41

import com.faire.mapper.config.MapperColumnConfig
import com.faire.mapper.config.MapperSheetSelector
import com.faire.mapper.iterator.N41MapperSheetIterator.Companion.ADDED_COLUMN_NAMES
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.rows.UnvalidatedRow
import com.faire.xlsx.sheets.UnvalidatedSheet

private const val MAX_HEADER_SEARCH_ROWS = 5

/**
 * Selector for N41 exports, whose header can sit below a title row. It picks the first of the top rows that names
 * every required column and adds the columns that [com.faire.mapper.iterator.N41MapperSheetIterator] writes.
 */
internal class N41MapperSheetSelector(
    private val requiredColumns: List<MapperColumnConfig>,
) : MapperSheetSelector() {
    override fun headerRow(sourceSheet: UnvalidatedSheet): UnvalidatedRow? {
        val rowIndex = sourceSheet.rows.take(MAX_HEADER_SEARCH_ROWS).indexOfFirst { isHeader(it) }
        val header = sourceSheet.rows.getOrNull(rowIndex) ?: return null
        val firstAddedColumnIndex = (header.cells.maxOfOrNull { it.columnIndex } ?: -1) + 1
        val addedCells = ADDED_COLUMN_NAMES.mapIndexed { offset, name ->
            UnvalidatedCell(columnIndex = firstAddedColumnIndex + offset, type = CellType.String, value = name)
        }
        return UnvalidatedRow(rowNumber = rowIndex + 1, cells = header.cells + addedCells, key = header.key)
    }

    private fun isHeader(row: UnvalidatedRow): Boolean {
        return requiredColumns.all { column -> row.cells.any { column.matchesInputColumnName(it.value) } }
    }
}
