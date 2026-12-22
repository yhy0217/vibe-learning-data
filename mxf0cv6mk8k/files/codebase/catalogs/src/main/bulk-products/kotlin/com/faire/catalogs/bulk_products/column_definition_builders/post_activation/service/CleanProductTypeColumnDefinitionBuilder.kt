package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.PRODUCT_INFO_GROUP_COLUMN_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.FilterableColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CleanProductTypeColumnDefinitionBuilder @Inject constructor(
    private val taxonomyLoader: BaseTaxonomyLoader,
) : FilterableColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData> {
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.product_type_header"),
            identifier = ProductColumnIdentifier.CLEAN_PRODUCT_TYPE,
            width = 35,
            overrideMandatoryOptionalTextColor = null,
            overrideHeaderColor = PRODUCT_INFO_GROUP_COLUMN_COLOR,
            values = taxonomyLoader.getAllTypes()
                .asSequence()
                .filter { taxonomyType ->
                    val filterTokens = exportColumnFilters?.taxonomyTypes
                    filterTokens.isNullOrEmpty() || filterTokens.contains(taxonomyType.token!!.toToken())
                }
                .mapNotNull { it.cleanName?.trim() }
                .distinct()
                .toList(),
            writeFunction = { it.cleanProductType },
            decorator = { this.cleanProductType = it },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        // When using LMM prediction, product type is optional
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.product_type_description_v3"),
            validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = null,
        )
    }
}
