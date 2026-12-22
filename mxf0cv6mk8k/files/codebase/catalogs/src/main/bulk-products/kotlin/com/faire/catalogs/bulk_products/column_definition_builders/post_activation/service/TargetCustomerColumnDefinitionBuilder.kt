package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.TARGET_CUSTOMER
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.PRODUCT_INFO_GROUP_COLUMN_COLOR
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
internal class TargetCustomerColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = "Target Customer", // TODO: FD-115484
            identifier = TARGET_CUSTOMER,
            overrideHeaderColor = PRODUCT_INFO_GROUP_COLUMN_COLOR,
            values = TargetCustomerLocalizedStrings.getValidTargetCustomers().map {
                TargetCustomerLocalizedStrings.getDisplayName(stringTranslator, it)
            },
            writeFunction = { it.targetCustomer },
            decorator = { this.targetCustomer = it },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = "WIP description", // TODO: FD-115484
            validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.mandatory_subheader"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
        )
    }
}
