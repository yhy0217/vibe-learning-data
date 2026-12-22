package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.PRODUCT_INFO_GROUP_COLUMN_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableIntegerColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PostActivationCaseSizeColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {

    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        val displayName = stringTranslator.get("xlsx_bulk_uploader.case_size_header")

        return EditableIntegerColumn(
            columnIndex = columnIndex,
            displayName = displayName,
            identifier = ProductColumnIdentifier.CASE_QUANTITY,
            overrideHeaderColor = PRODUCT_INFO_GROUP_COLUMN_COLOR,
            width = null,
            overrideMandatoryOptionalTextColor = null,
            decorator = { this.caseQuantity = it },
            writeFunction = { it.caseQuantity },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val mandatoryOrOptionalText = stringTranslator.get(
            "xlsx_bulk_uploader.mandatory_case_size",
            SellingMethod.toLocalizedString(SellingMethod.BY_THE_ITEM, stringTranslator),
            SellingMethod.toLocalizedString(SellingMethod.OPEN_SIZING, stringTranslator),
        )
        val exampleText = bulkUploaderLocalizedStrings.getExampleWithText("5")

        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.case_quantity_description"),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_number_valid_text"),
            mandatoryOrOptionalText = mandatoryOrOptionalText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = exampleText,
        )
    }
}
