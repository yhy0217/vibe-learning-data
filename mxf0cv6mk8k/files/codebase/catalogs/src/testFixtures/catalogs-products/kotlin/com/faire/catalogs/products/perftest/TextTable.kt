package com.faire.catalogs.products.perftest

internal object TextTable {
    /** Renders [rows] as aligned plain-text lines, padding [rightAlignedColumns] on the left. */
    fun render(rows: List<List<String>>, rightAlignedColumns: Set<Int>): List<String> {
        val widths = rows.first().indices.map { column -> rows.maxOf { it[column].length } }
        return rows.map { row ->
            row.mapIndexed { column, cell ->
                if (column in rightAlignedColumns) cell.padStart(widths[column]) else cell.padEnd(widths[column])
            }.joinToString("  ").trimEnd()
        }
    }
}
