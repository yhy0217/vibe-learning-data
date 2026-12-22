package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableIntegerColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PostActivationMinOrderQuantityColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        return EditableIntegerColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
            identifier = identifier,
            overrideHeaderColor = PostActivationLinesheetStyleProperties.PRODUCT_INFO_GROUP_COLUMN_COLOR,
            width = null,
            overrideMandatoryOptionalTextColor = null,
            decorator = { this.minOrderQuantity = it },
            writeFunction = { it.minOrderQuantity },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val mandatoryText = stringTranslator.get("xlsx_bulk_uploader.mandatory_subheader")

        val exampleTextValue = "10"

        stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_description")
        bulkUploaderLocalizedStrings.getExampleWithText(exampleTextValue)
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.moq_description"),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_number_valid_text"),
            mandatoryOrOptionalText = mandatoryText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = null,
        )
    }
}
