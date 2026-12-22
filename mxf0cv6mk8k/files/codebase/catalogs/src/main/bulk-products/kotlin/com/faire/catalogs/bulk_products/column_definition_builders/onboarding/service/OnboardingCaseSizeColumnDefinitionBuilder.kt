package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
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
internal class OnboardingCaseSizeColumnDefinitionBuilder @Inject constructor() :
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
            width = OnboardingLinesheetStyleProperties.SMALL_COLUMN_WIDTH,
            overrideHeaderColor = OnboardingLinesheetStyleProperties.REQUIRED_HEADER_COLOR,
            overrideMandatoryOptionalTextColor = OnboardingLinesheetStyleProperties.REQUIRED_HEADER_TEXT_COLOR,
            decorator = { this.caseQuantity = it },
            writeFunction = { it.caseQuantity },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.case_size")

        val exampleText = "5".withExamplePrefix(stringTranslator)

        return ColumnDefinitionSheetValues(
            descriptionText = descriptionText,
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.any_number_valid_text"),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.required"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = exampleText,
        )
    }
}
