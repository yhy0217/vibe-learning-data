package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.xlsx.cells.CellType
import com.faire.xlsx.cells.ReadableCell
import com.faire.xlsx.cells.WritableCell
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn

internal data class EditableProductAttributeColumn constructor(
    override val columnIndex: Int,
    override val displayName: String,
    override val identifier: ColumnIdentifier,
    override val width: Int?,
    override val overrideHeaderColor: ColumnHeaderColor?,
    override val overrideMandatoryOptionalTextColor: XlsxColorType? = null,
    private val productTaxonomyAttributeValues: ProductTaxonomyAttributeValues,
    private val stringTranslator: StringTranslator,
    /**
     * When true, a blank cell leaves the product's current value alone instead of clearing it.
     */
    private val keepValueWhenBlank: Boolean = false,
) : EditableConstrainedStringValueColumn<ProductOrOptionData>(
    columnIndex = columnIndex,
    displayName = displayName,
    identifier = identifier,
    values = productTaxonomyAttributeValues.values.asSequence().mapNotNull { it.value_ }.sorted().toList(),
    width = width,
    overrideHeaderColor = overrideHeaderColor,
    overrideMandatoryOptionalTextColor = overrideMandatoryOptionalTextColor,
    stringTranslator = stringTranslator,
) {
    override fun decorate(
        entity: ProductOrOptionData,
        cell: ReadableCell<ProductOrOptionData, String>,
    ): ProductOrOptionData {
        val attributeValue = cell.value
        if (attributeValue.isBlank() && keepValueWhenBlank) {
            return entity
        }
        val matchedAttributeValue = if (attributeValue.isBlank()) null else filterForValue(attributeValue)

        entity.attributes[identifier] = matchedAttributeValue

        return entity
    }

    override fun write(entity: ProductOrOptionData): WritableCell {
        val attributeValue = entity.attributes[identifier]
        val value = attributeValue?.values?.singleOrNull()?.value_
        return WritableCell(columnIndex = columnIndex, type = CellType.String, value = value)
    }

    // Filter ProductTaxonomyAttributeValues object that has all possible values
    // down to ProductTaxonomyAttributeValues object with just one attribute value
    private fun filterForValue(attributeValue: String): ProductTaxonomyAttributeValues {
        return productTaxonomyAttributeValues.copy(
            values = productTaxonomyAttributeValues.values.filter { it.value_.equals(attributeValue, ignoreCase = true) },
        )
    }
}
