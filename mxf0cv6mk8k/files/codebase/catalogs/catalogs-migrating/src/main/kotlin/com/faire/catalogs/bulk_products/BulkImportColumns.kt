package com.faire.catalogs.bulk_products

import com.faire.xlsx.cells.UnvalidatedCell
import com.faire.xlsx.columns.ColumnDefinition

/**
 * Preserves imports from older Faire templates that repeated English name and description columns for regional locales.
 * When an identifier repeats, the first non-blank cell in each row supplies the value and later cells cannot overwrite it.
 * Columns with unique identifiers are read as before, including blank cells.
 */
class BulkImportColumns<T>(definitions: List<ColumnDefinition<T>>) {
    val primaryDefinitions: List<ColumnDefinition<T>> = definitions.distinctBy { it.identifier }

    private val duplicateIndicesByPrimaryIndex = definitions
        .groupBy { it.identifier }
        .values
        .filter { it.size > 1 }
        .associate { columns -> columns.first().columnIndex to columns.map { it.columnIndex } }

    fun valueAt(primaryIndex: Int, cellsByColumnIndex: Map<Int, UnvalidatedCell>): String? {
        return duplicateIndicesByPrimaryIndex[primaryIndex]?.firstNotNullOfOrNull { index ->
            cellsByColumnIndex[index]?.value?.takeUnless { it.isBlank() }
        } ?: cellsByColumnIndex[primaryIndex]?.value
    }
}
