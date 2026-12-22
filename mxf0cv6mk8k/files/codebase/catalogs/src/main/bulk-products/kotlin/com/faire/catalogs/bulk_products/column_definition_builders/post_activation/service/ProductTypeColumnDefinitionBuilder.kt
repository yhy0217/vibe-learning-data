package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductTypeLegacyNameMapper
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.PRODUCT_INFO_GROUP_COLUMN_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.FilterableColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.EditableProductTypeColumn
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class ProductTypeColumnDefinitionBuilder @Inject constructor(
    private val taxonomyLoader: BaseTaxonomyLoader,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val productTypeRenameMapper: ProductTypeLegacyNameMapper,
) : FilterableColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData> {
        return EditableProductTypeColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.product_type_header"),
            identifier = ProductColumnIdentifier.PRODUCT_TYPE,
            width = 35,
            overrideMandatoryOptionalTextColor = null,
            overrideHeaderColor = PRODUCT_INFO_GROUP_COLUMN_COLOR,
            values = taxonomyLoader.getAllTypes()
                .asSequence()
                .filter { taxonomyType ->
                    val filterTokens = exportColumnFilters?.taxonomyTypes
                    filterTokens.isNullOrEmpty() || filterTokens.contains(taxonomyType.token!!.toToken())
                }
                .map { it.name!!.trim() }
                .toList(),
            stringTranslator = stringTranslator,
            productTypeRenameMapper = productTypeRenameMapper,
            currentUserLocaleKeyProvider = localeKeyProvider,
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
