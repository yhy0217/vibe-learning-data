package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.StringTranslator
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.ProductOptionDatabaseConstraints.GTIN_MAX_LENGTH
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableStringColumn
import com.faire.xlsx.result.XlsxError
import com.faire.xlsx.result.XlsxResult
import com.faire.xlsx.result.XlsxResult.Failure

internal class EditableGtinColumn(
    columnIndex: Int,
    displayName: String,
    identifier: ColumnIdentifier = ProductColumnIdentifier.GTIN,
    overrideHeaderColor: ColumnHeaderColor? = null,
    width: Int? = null,
    overrideMandatoryOptionalTextColor: XlsxColorType? = null,
    decorator: ProductOrOptionData.(String) -> Unit,
    writeFunction: (ProductOrOptionData) -> String?,
    private val stringTranslator: StringTranslator,
) : EditableStringColumn<ProductOrOptionData>(
    columnIndex = columnIndex,
    displayName = displayName,
    identifier = identifier,
    overrideHeaderColor = overrideHeaderColor,
    width = width,
    maxValueLength = GTIN_MAX_LENGTH,
    decorator = decorator,
    writeFunction = writeFunction,
    stringTranslator = stringTranslator,
    overrideMandatoryOptionalTextColor = overrideMandatoryOptionalTextColor,
) {
    override fun readAndValidate(cellValue: String): XlsxResult<ReadableCell<ProductOrOptionData, String>> {
        val result = super.readAndValidate(cellValue)
        if (result is Failure) return result
        val trimmed = cellValue.trim()
        if (trimmed.isBlank() || GlobalTradeItemNumber.create(trimmed) is GlobalTradeItemNumber) {
            return result
        }
        val args = mapOf("column" to displayName)
        return Failure(
            XlsxError(
                englishMessage = stringTranslator.get(ENGLISH, GTIN_INVALID_KEY, args),
                localizedMessage = stringTranslator.get(GTIN_INVALID_KEY, args),
                key = GTIN_INVALID_KEY,
            ),
        )
    }

    companion object {
        const val GTIN_INVALID_KEY = "xlsx_bulk_uploader.column_validation.error.gtin_invalid"
    }
}
