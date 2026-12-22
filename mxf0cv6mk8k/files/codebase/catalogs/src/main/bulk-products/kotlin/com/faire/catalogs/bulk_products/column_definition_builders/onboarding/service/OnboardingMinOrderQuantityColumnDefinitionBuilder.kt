package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.NORMAL_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_TEXT_COLOR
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
internal class OnboardingMinOrderQuantityColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        val width = NORMAL_COLUMN_WIDTH

        val overrideHeaderColor = REQUIRED_HEADER_COLOR

        val overrideMandatoryOptionalTextColor = REQUIRED_HEADER_TEXT_COLOR

        return EditableIntegerColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
            identifier = identifier,
            width = width,
            overrideHeaderColor = overrideHeaderColor,
            overrideMandatoryOptionalTextColor = overrideMandatoryOptionalTextColor,
            decorator = { this.minOrderQuantity = it },
            writeFunction = { it.minOrderQuantity },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val descriptionText =
            stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.minimum_order_quantity_v2")

        val mandatoryText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.required")

        val exampleTextValue = "10"

        return ColumnDefinitionSheetValues(
            descriptionText = descriptionText,
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.vbs.moq_valid_values"),
            mandatoryOrOptionalText = mandatoryText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = bulkUploaderLocalizedStrings.getExampleWithText(exampleTextValue),
        )
    }
}
