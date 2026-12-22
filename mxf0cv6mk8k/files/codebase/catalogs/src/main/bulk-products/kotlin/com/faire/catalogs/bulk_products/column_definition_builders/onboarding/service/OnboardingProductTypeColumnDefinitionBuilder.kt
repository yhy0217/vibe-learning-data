package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.SMALL_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.service.FilterableColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnboardingProductTypeColumnDefinitionBuilder @Inject constructor(
    private val taxonomyLoader: BaseTaxonomyLoader,
) : FilterableColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData> {
        /**
         * The onboarding spreadsheet does not support taxonomy type column filters
         */
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.product_type_header"),
            identifier = PRODUCT_TYPE,
            width = SMALL_COLUMN_WIDTH,
            overrideHeaderColor = OPTIONAL_HEADER_COLOR,
            overrideMandatoryOptionalTextColor = OPTIONAL_HEADER_TEXT_COLOR,
            values = taxonomyLoader.getAllTypes().map { it.name!!.trim() },
            legacyValuesMapping = mapOf(
                "Mantel" to "Mantelerías",
            ),
            writeFunction = { it.productType },
            decorator = { this.productType = it },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.product_type"),
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.see_data_options_sheet",
                bulkUploaderLocalizedStrings.getDataOptions(),
            ),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.product_type")
                .withExamplePrefix(stringTranslator),
        )
    }
}
