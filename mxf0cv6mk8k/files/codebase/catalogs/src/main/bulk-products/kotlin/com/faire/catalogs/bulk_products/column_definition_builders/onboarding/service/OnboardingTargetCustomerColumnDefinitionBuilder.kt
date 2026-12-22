package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARGET_CUSTOMER
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.SMALL_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.taxonomy.TargetCustomerLocalizedStrings
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnboardingTargetCustomerColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = "Target Customer", // TODO: FD-115484
            identifier = TARGET_CUSTOMER,
            width = SMALL_COLUMN_WIDTH,
            overrideHeaderColor = OPTIONAL_HEADER_COLOR,
            overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
            values = TargetCustomerLocalizedStrings.getValidTargetCustomers().map {
                TargetCustomerLocalizedStrings.getDisplayName(stringTranslator, it)
            },
            writeFunction = { it.cleanProductType },
            decorator = { this.cleanProductType = it },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = "WIP description", // TODO: FD-115484
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.see_data_options_sheet",
                bulkUploaderLocalizedStrings.getDataOptions(),
            ),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = "WIP example", // TODO: FD-115484
        )
    }
}
