package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.withExamplePrefix
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.PRODUCT_INFO_GROUP_COLUMN_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType.CASE_PACK
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.catalogs.bulk_products.service.SellingMethod.BY_THE_CASE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PostActivationSellingMethodColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        return when (identifier) {
            SELLING_METHOD -> buildSellingMethod(columnIndex)
            MIN_ORDER_QUANTITY_TYPE -> buildMinOrderQuantityTypeColumnDefinition(columnIndex)
            else -> throw IllegalArgumentException("Unknown column identifier: $identifier")
        }
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return when (identifier) {
            SELLING_METHOD -> buildSellingMethodSheetValue()
            MIN_ORDER_QUANTITY_TYPE -> buildMinOrderQuantityTypeSheetValue()
            else -> throw IllegalArgumentException("Unknown column identifier: $identifier")
        }
    }

    private fun buildSellingMethod(columnIndex: Int): ColumnDefinition<ProductOrOptionData> {
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.selling_method_header"),
            identifier = SELLING_METHOD,
            overrideHeaderColor = PRODUCT_INFO_GROUP_COLUMN_COLOR,
            values = SellingMethod.entries.map { sellingMethod ->
                SellingMethod.toLocalizedString(sellingMethod, stringTranslator)
            },
            writeFunction = { productOrOptionData ->
                val sellingMethod = productOrOptionData.deriveSellingMethodForWritingToSpreadsheet()
                SellingMethod.toLocalizedString(sellingMethod, stringTranslator)
            },
            decorator = { sellingMethodString ->
                setSellingMethod(SellingMethod.from(sellingMethodString.trim(), stringTranslator))
            },
            stringTranslator = stringTranslator,
            legacyValuesMapping = mapOf(
                "Offene Größen" to stringTranslator.get("xlsx_bulk_uploader.open_sizing_selling_method"),
            ),
        )
    }

    private fun buildMinOrderQuantityTypeColumnDefinition(columnIndex: Int): ColumnDefinition<ProductOrOptionData> {
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get(
                "xlsx_bulk_uploader.moq_type_header",
            ),
            identifier = MIN_ORDER_QUANTITY_TYPE,
            overrideHeaderColor = PRODUCT_INFO_GROUP_COLUMN_COLOR,
            width = null,
            overrideMandatoryOptionalTextColor = null,
            decorator = { minOrderQuantityType = MinOrderQuantityType.from(it.trim(), stringTranslator) ?: CASE_PACK },
            writeFunction = { productOrOptionData ->
                val moqType = productOrOptionData.minOrderQuantityType ?: CASE_PACK
                MinOrderQuantityType.toLocalizedString(moqType, stringTranslator)
            },
            values = listOf(
                stringTranslator.get("xlsx_bulk_uploader.case_pack_moq_type"),
                stringTranslator.get("xlsx_bulk_uploader.open_sizing_moq_type"),
            ),
            legacyValuesMapping = mapOf(
                "Dimensionnement ouvert" to stringTranslator.get("xlsx_bulk_uploader.open_sizing_moq_type"),
                "Offene Dimensionierung" to stringTranslator.get("xlsx_bulk_uploader.open_sizing_moq_type"),
                "Kofferpackung" to stringTranslator.get("xlsx_bulk_uploader.case_pack_moq_type"),
                "Boîte de carton" to stringTranslator.get("xlsx_bulk_uploader.case_pack_moq_type"),
                "Paquete por caja" to stringTranslator.get("xlsx_bulk_uploader.case_pack_moq_type"),
            ),
            stringTranslator = stringTranslator,
        )
    }

    private fun buildSellingMethodSheetValue(): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.selling_method_description"),
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.see_data_options_sheet",
                bulkUploaderLocalizedStrings.getDataOptions(),
            ),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.mandatory_subheader"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = SellingMethod.toLocalizedString(BY_THE_CASE, stringTranslator)
                .withExamplePrefix(stringTranslator),
        )
    }

    private fun buildMinOrderQuantityTypeSheetValue(): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.moq_type_description"),
            validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
            mandatoryOrOptionalText = stringTranslator.get(
                "xlsx_bulk_uploader.optional_moq_type_subheader",
                stringTranslator.get("xlsx_bulk_uploader.case_pack_moq_type"),
            ),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = null,
        )
    }
}
