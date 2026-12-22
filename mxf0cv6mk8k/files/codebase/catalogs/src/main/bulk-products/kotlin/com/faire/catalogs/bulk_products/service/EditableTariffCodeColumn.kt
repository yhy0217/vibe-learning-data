package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.remove
import com.faire.localization.StringTranslator
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.cells.WritableCell
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.result.XlsxResult
import com.faire.xlsx.result.XlsxResult.Failure
import com.faire.xlsx.result.XlsxResult.Success
import com.faire.xlsx.result.getXlsxError

internal data class EditableTariffCodeColumn(
    override val columnIndex: Int,
    override val displayName: String,
    override val identifier: ColumnIdentifier = ProductColumnIdentifier.TARIFF_CODE,
    override val overrideHeaderColor: ColumnHeaderColor? = null,
    override val width: Int? = null,
    override val maxValueLength: Int? = null,
    override val overrideMandatoryOptionalTextColor: XlsxColorType? = null,
    private val stringTranslator: StringTranslator,
) : ColumnDefinition<ProductOrOptionData> {
    override val isReadOnly = false
    override val isHidden = false

    override val cellType: CellType
        get() = CellType.String

    override fun readAndValidate(cellValue: String): XlsxResult<ReadableCell<ProductOrOptionData, String>> {
        val trimmed = cellValue.trim().remove(',').remove('.')

        if (trimmed.isNotBlank() && trimmed.length != TARIFF_VALUE_LENGTH) {
            return Failure(
                stringTranslator.getXlsxError(
                    "xlsx_bulk_uploader.column_validation.error.tariff_number_of_digits",
                    displayName,
                    TARIFF_VALUE_LENGTH,
                ),
            )
        }
        if (trimmed.any { !it.isDigit() }) {
            return Failure(
                stringTranslator.getXlsxError("xlsx_bulk_uploader.column_validation.error.tariff_only_digits", displayName),
            )
        }

        return Success(ReadableCell(columnIndex = columnIndex, type = cellType, value = trimmed, decorator = ::decorate))
    }

    override fun write(entity: ProductOrOptionData): WritableCell {
        return WritableCell(columnIndex = columnIndex, type = cellType, value = entity.tariffCode)
    }

    fun decorate(entity: ProductOrOptionData, cell: ReadableCell<ProductOrOptionData, String>): ProductOrOptionData {
        return entity.apply { tariffCode = cell.value }
    }

    companion object {
        const val TARIFF_VALUE_LENGTH = 6
    }
}
