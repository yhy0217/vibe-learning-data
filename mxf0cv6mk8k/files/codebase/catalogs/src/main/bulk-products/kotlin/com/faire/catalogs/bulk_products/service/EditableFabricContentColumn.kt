package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation.Companion.MAX_CONTENT_LENGTH
import com.faire.localization.StringTranslator
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.cells.WritableCell
import com.faire.xlsx.colors.XlsxColorEnum.DARK_PINK
import com.faire.xlsx.colors.XlsxColorEnum.LIGHT_PINK
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.result.XlsxResult
import com.faire.xlsx.result.XlsxResult.Failure
import com.faire.xlsx.result.XlsxResult.Success
import com.faire.xlsx.result.getXlsxError

internal data class EditableFabricContentColumn(
    override val displayName: String,
    override val columnIndex: Int,
    override val width: Int = 60,
    override val overrideHeaderColor: ColumnHeaderColor = ColumnHeaderColor(
        primary = DARK_PINK.color,
        secondary = LIGHT_PINK.color,
    ),
    override val overrideMandatoryOptionalTextColor: XlsxColorType? = null,
    private val stringTranslator: StringTranslator,
) : ColumnDefinition<ProductOrOptionData> {
    override val identifier = ProductColumnIdentifier.FABRIC_CONTENT
    override val isReadOnly = false
    override val isHidden = false
    override val maxValueLength: Int? = MAX_CONTENT_LENGTH

    override val cellType: CellType
        get() = CellType.String

    override fun write(entity: ProductOrOptionData): WritableCell {
        return WritableCell(
            columnIndex = columnIndex,
            type = cellType,
            value = entity.fabricContent,
        )
    }

    override fun readAndValidate(cellValue: String): XlsxResult<ReadableCell<ProductOrOptionData, String>> {
        val trimmed = cellValue.trim()
        if (maxValueLength != null && trimmed.length > maxValueLength) {
            return Failure(
                stringTranslator.getXlsxError("backend_csv.column_validation.error.max_length", displayName, maxValueLength),
            )
        }
        return Success(ReadableCell(columnIndex = columnIndex, type = cellType, value = trimmed, decorator = ::decorate))
    }

    private fun decorate(
        entity: ProductOrOptionData,
        cell: ReadableCell<ProductOrOptionData, String>,
    ): ProductOrOptionData {
        val cellValue = cell.value
        entity.fabricContent = cellValue
        return entity
    }
}
