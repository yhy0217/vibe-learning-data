package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation.Companion.MAX_CONTENT_LENGTH
import com.faire.localization.StringTranslator
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableStringColumn

internal class EditableIngredientsColumn(
    displayName: String,
    columnIndex: Int,
    identifier: ColumnIdentifier,
    width: Int?,
    overrideHeaderColor: ColumnHeaderColor? = null,
    overrideMandatoryOptionalTextColor: XlsxColorType? = null,
    stringTranslator: StringTranslator,
) : EditableStringColumn<ProductOrOptionData>(
    displayName = displayName,
    columnIndex = columnIndex,
    identifier = identifier,
    width = width,
    overrideHeaderColor = overrideHeaderColor,
    overrideMandatoryOptionalTextColor = overrideMandatoryOptionalTextColor,
    decorator = { this.ingredients = it },
    writeFunction = { it.ingredients },
    stringTranslator = stringTranslator,
) {
    override val isReadOnly = false
    override val isHidden = false
    override val maxValueLength: Int = MAX_CONTENT_LENGTH
}
