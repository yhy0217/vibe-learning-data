package com.faire.catalogs.bulk_products.column_definition_builders.service

import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.xlsx.columns.ColumnIdentifier
import jakarta.inject.Inject

/**
 * Column definitions should not implement this class directly. Implement one of:
 * - [FilterableColumnDefinitionBuilder]
 * - [UnfilteredColumnDefinitionBuilder]
 */
internal abstract class ColumnDefinitionBuilder<T> {
    @Inject
    protected lateinit var stringTranslator: StringTranslator

    @Inject
    protected lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    abstract fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues
}
