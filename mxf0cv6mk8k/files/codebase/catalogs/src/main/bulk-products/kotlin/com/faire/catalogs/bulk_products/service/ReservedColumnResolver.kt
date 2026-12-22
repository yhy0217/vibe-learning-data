package com.faire.catalogs.bulk_products.service

import com.faire.common.mapToSet
import com.faire.xlsx.rows.UnvalidatedRow

internal object ReservedColumnResolver {
    fun unidentifiedColumnPositions(
        columnIdentifiers: List<String>,
        identifiedColumnIdentifiers: Set<String>,
    ): List<Int> {
        val firstPositionAfterProductColumns = columnIdentifiers.indexOfLast { it in identifiedColumnIdentifiers } + 1
        val seenReservedIdentifiers = mutableSetOf<String>()
        return columnIdentifiers.withIndex()
            .filter { (position, identifier) ->
                if (ImportResultColumnIdentifier.isReserved(identifier)) {
                    position < firstPositionAfterProductColumns || !seenReservedIdentifiers.add(identifier)
                } else {
                    identifier !in identifiedColumnIdentifiers
                }
            }
            .map { it.index }
    }

    fun reservedColumnIndices(identifierRow: UnvalidatedRow): Set<Int> {
        return identifierRow.cells
            .filter { ImportResultColumnIdentifier.isReserved(it.value) }
            .mapToSet { it.columnIndex }
    }

    fun isBlankOutsideReservedColumns(row: UnvalidatedRow, reservedColumnIndices: Set<Int>): Boolean {
        return row.cells.all { it.columnIndex in reservedColumnIndices || it.value.isBlank() }
    }
}
