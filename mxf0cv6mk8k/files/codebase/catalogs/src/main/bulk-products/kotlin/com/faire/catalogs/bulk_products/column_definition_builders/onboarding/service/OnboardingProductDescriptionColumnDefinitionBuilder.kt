package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.NORMAL_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.MAX_DESCRIPTION_LENGTH
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableStringColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnboardingProductDescriptionColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.description_header"),
            identifier = identifier,
            width = NORMAL_COLUMN_WIDTH,
            maxValueLength = MAX_DESCRIPTION_LENGTH,
            overrideHeaderColor = REQUIRED_HEADER_COLOR,
            overrideMandatoryOptionalTextColor = REQUIRED_HEADER_TEXT_COLOR,
            decorator = { this.description = it },
            writeFunction = { it.description },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.description"),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.description_valid_values"),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.required"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.description")
                .withExamplePrefix(stringTranslator),
        )
    }
}
