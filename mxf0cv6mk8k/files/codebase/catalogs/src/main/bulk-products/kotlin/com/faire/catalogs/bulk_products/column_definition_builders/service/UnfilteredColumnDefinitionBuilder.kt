package com.faire.catalogs.bulk_products.column_definition_builders.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier

internal abstract class UnfilteredColumnDefinitionBuilder<T> : ColumnDefinitionBuilder<T>() {
    abstract fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<T>?

    open fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        brandToken: Token<BRAND>?,
    ): ColumnDefinition<T>? {
        return buildColumnDefinition(identifier, columnIndex)
    }
}
