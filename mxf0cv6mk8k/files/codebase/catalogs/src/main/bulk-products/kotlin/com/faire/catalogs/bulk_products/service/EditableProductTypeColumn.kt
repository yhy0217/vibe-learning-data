package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductTypeLegacyNameMapper
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import misk.scope.ActionScoped

internal class EditableProductTypeColumn(
    override val columnIndex: Int,
    override val displayName: String,
    override val identifier: ColumnIdentifier,
    override val width: Int?,
    override val overrideHeaderColor: ColumnHeaderColor?,
    override val overrideMandatoryOptionalTextColor: XlsxColorType? = null,
    values: List<String>,
    stringTranslator: StringTranslator,
    private val productTypeRenameMapper: ProductTypeLegacyNameMapper,
    private val currentUserLocaleKeyProvider: ActionScoped<LocaleKey>,
) : EditableConstrainedStringValueColumn<ProductOrOptionData>(
    columnIndex = columnIndex,
    displayName = displayName,
    identifier = identifier,
    values = values,
    width = width,
    writeFunction = { it.productType },
    decorator = { this.productType = it },
    overrideHeaderColor = overrideHeaderColor,
    overrideMandatoryOptionalTextColor = overrideMandatoryOptionalTextColor,
    stringTranslator = stringTranslator,
) {
    override fun matchValue(input: String): String? {
        val localeKey = currentUserLocaleKeyProvider.get()

        val mappedTaxonomyToken = productTypeRenameMapper.getTaxonomyTokenOrNull(localeKey, input)
        return if (mappedTaxonomyToken != null) {
            /**
             * This will be manually mapped to a taxonomy token later. Pass back the same value
             */
            input
        } else {
            super.matchValue(input)
        }
    }
}
