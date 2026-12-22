package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.localization.StringTranslator
import com.faire.xlsx.colors.XlsxColorEnum
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.EditableBooleanColumn

internal class EditablePreorderableColumn(
    override val columnIndex: Int,
    override val displayName: String,
    override val width: Int? = null,
    override val maxValueLength: Int? = null,
    override val overrideHeaderColor: ColumnHeaderColor = ColumnHeaderColor(
        primary = XlsxColorEnum.DARK_BLUE.color,
        secondary = XlsxColorEnum.LIGHT_BLUE.color,
    ),
    override val overrideMandatoryOptionalTextColor: XlsxColorType? = null,
    trueValueString: String,
    falseValueString: String,
    stringTranslator: StringTranslator,
) : EditableBooleanColumn<ProductOrOptionData>(
    columnIndex = columnIndex,
    displayName = displayName,
    identifier = ProductColumnIdentifier.PREORDERABLE,
    overrideHeaderColor = overrideHeaderColor,
    decorator = ProductOrOptionData::decorator,
    writeFunction = { it.preorderable },
    trueValueString = trueValueString,
    falseValueString = falseValueString,
    stringTranslator = stringTranslator,
    overrideMandatoryOptionalTextColor = overrideMandatoryOptionalTextColor,
)

private fun ProductOrOptionData.decorator(value: Boolean?) {
    preorderable = value
}
