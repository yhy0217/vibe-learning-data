package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.WIDE_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.BrandBulkProductsColumnSetGenerator.Companion.MAX_DESCRIPTION_LENGTH
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.InternalTranslationOverride
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.proto.data.Product
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableStringColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class OnboardingProductDescriptionLanguagesColumnDefinitionBuilder @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val keyColumnProvider: KeyColumnProvider,
) : UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        val isRequired = getIsRequired(identifier)

        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = getDisplayName(identifier),
            identifier = identifier,
            width = WIDE_COLUMN_WIDTH,
            maxValueLength = MAX_DESCRIPTION_LENGTH,
            overrideHeaderColor = if (isRequired) REQUIRED_HEADER_COLOR else OPTIONAL_HEADER_COLOR,
            overrideMandatoryOptionalTextColor = if (isRequired) REQUIRED_HEADER_TEXT_COLOR else OPTIONAL_HEADER_TEXT_COLOR,
            decorator = getDecorator(identifier),
            writeFunction = getWriteFunction(identifier),
            stringTranslator = stringTranslator,
        )
    }

    private fun getIsRequired(identifier: ColumnIdentifier): Boolean {
        val keyColumns = setOf(keyColumnProvider.get(), keyColumnProvider.getFallback())
        return identifier in keyColumns
    }

    private fun getDisplayName(identifier: ColumnIdentifier): String {
        val key = when (identifier) {
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH -> "xlsx_bulk_uploader.description_header_english"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH -> "xlsx_bulk_uploader.description_header_french"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_GERMAN -> "xlsx_bulk_uploader.description_header_german"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_ITALIAN -> "xlsx_bulk_uploader.description_header_italian"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_SPANISH -> "xlsx_bulk_uploader.description_header_spanish"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_DUTCH -> "xlsx_bulk_uploader.description_header_dutch"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_PORTUGUESE -> "xlsx_bulk_uploader.description_header_portuguese"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_SWEDISH -> "xlsx_bulk_uploader.description_header_swedish"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_DANISH -> "xlsx_bulk_uploader.description_header_danish"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH -> "xlsx_bulk_uploader.description_header_polish"
            else -> throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
        }

        return stringTranslator.get(key)
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val mandatoryOrOptionalText = if (getIsRequired(identifier)) {
            stringTranslator.get("xlsx_bulk_uploader.mandatory_subheader")
        } else {
            stringTranslator.get("xlsx_bulk_uploader.optional_subheader")
        }

        return ColumnDefinitionSheetValues(
            descriptionText = getDescription(identifier),
            validValuesText = stringTranslator.get("xlsx_bulk_uploader.description_valid_values"),
            mandatoryOrOptionalText = mandatoryOrOptionalText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.description")
                .withExamplePrefix(stringTranslator),
        )
    }

    private fun getDescription(identifier: ColumnIdentifier): String {
        val key = when (identifier) {
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH -> "xlsx_bulk_uploader.description_description_english"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH -> "xlsx_bulk_uploader.description_description_french"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_GERMAN -> "xlsx_bulk_uploader.description_description_german"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_ITALIAN -> "xlsx_bulk_uploader.description_description_italian"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_SPANISH -> "xlsx_bulk_uploader.description_description_spanish"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_DUTCH -> "xlsx_bulk_uploader.description_description_dutch"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_PORTUGUESE -> "xlsx_bulk_uploader.description_description_portuguese"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_SWEDISH -> "xlsx_bulk_uploader.description_description_swedish"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_DANISH -> "xlsx_bulk_uploader.description_description_danish"
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH -> "xlsx_bulk_uploader.description_description_polish"
            else -> throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
        }

        return stringTranslator.get(key)
    }

    private fun getLocaleKeyFromColumnIdentifier(identifier: ColumnIdentifier): LocaleKey {
        return when (identifier) {
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_ENGLISH -> LocaleKey.ENGLISH
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_FRENCH -> LocaleKey.FRENCH
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_GERMAN -> LocaleKey.GERMAN
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_ITALIAN -> LocaleKey.ITALIAN
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_SPANISH -> LocaleKey.SPANISH
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_DUTCH -> LocaleKey.DUTCH
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_PORTUGUESE -> LocaleKey.PORTUGUESE
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_SWEDISH -> LocaleKey.SWEDISH
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_DANISH -> LocaleKey.DANISH
            ProductColumnIdentifier.PRODUCT_DESCRIPTION_POLISH -> LocaleKey.POLISH
            else -> throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
        }
    }

    private fun getDecorator(identifier: ColumnIdentifier): (ProductOrOptionData.(String) -> Unit) {
        val localeKey = getLocaleKeyFromColumnIdentifier(identifier)

        // Set the un-translated description if the column locale is the same as the brand's primary locale
        if (localeKey.hasSameLanguageAs(localeKeyProvider.get())) {
            return { this.description = it }
        }
        return { value ->
            this.addOrUpdateProductTranslationOverride(
                InternalTranslationOverride(
                    fieldName = Product.TranslatableField.DESCRIPTION.name,
                    value = value,
                    localeKey = localeKey,
                ),
            )
        }
    }

    private fun getWriteFunction(identifier: ColumnIdentifier): ((ProductOrOptionData) -> String?) {
        val localeKey = getLocaleKeyFromColumnIdentifier(identifier)
        // Return the un-translated name if the column locale is the same as the brand's primary locale
        if (localeKey.hasSameLanguageAs(localeKeyProvider.get())) {
            return { it.description }
        }
        return { option ->
            option.getProductTranslationOverride(
                fieldName = Product.TranslatableField.DESCRIPTION.name,
                localeKey = localeKey,
            )?.value
        }
    }
}
