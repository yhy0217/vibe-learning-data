package com.faire.catalogs.bulk_products.column_definition_builders.service

import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.filters.ExportColumnFilters

internal abstract class FilterableColumnDefinitionBuilder<T> : ColumnDefinitionBuilder<T>() {
    abstract fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<T>?
}
