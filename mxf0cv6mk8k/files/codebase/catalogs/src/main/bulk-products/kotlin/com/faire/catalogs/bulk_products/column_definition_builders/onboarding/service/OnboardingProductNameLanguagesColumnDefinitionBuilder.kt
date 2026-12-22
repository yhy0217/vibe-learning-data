package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.WIDE_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.KeyColumnProvider
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.settings.ProductNameMaxLengthResolver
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
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

@Singleton
internal class OnboardingProductNameLanguagesColumnDefinitionBuilder @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    private val keyColumnProvider: KeyColumnProvider,
    private val productNameMaxLengthResolver: ProductNameMaxLengthResolver,
) : UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        return buildColumnDefinition(identifier, columnIndex, brandToken = null)
    }

    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        brandToken: Token<BRAND>?,
    ): ColumnDefinition<ProductOrOptionData> {
        val isRequired = getIsRequired(identifier)

        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = getDisplayName(identifier),
            identifier = identifier,
            width = WIDE_COLUMN_WIDTH,
            maxValueLength = productNameMaxLengthResolver.maxLength(
                brandToken ?: brandTokenProvider.getIfInScope()?.getOrNull(),
            ),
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
            ProductColumnIdentifier.PRODUCT_NAME_ENGLISH -> "xlsx_bulk_uploader.product_name_header_english"
            ProductColumnIdentifier.PRODUCT_NAME_FRENCH -> "xlsx_bulk_uploader.product_name_header_french"
            ProductColumnIdentifier.PRODUCT_NAME_GERMAN -> "xlsx_bulk_uploader.product_name_header_german"
            ProductColumnIdentifier.PRODUCT_NAME_ITALIAN -> "xlsx_bulk_uploader.product_name_header_italian"
            ProductColumnIdentifier.PRODUCT_NAME_SPANISH -> "xlsx_bulk_uploader.product_name_header_spanish"
            ProductColumnIdentifier.PRODUCT_NAME_DUTCH -> "xlsx_bulk_uploader.product_name_header_dutch"
            ProductColumnIdentifier.PRODUCT_NAME_PORTUGUESE -> "xlsx_bulk_uploader.product_name_header_portuguese"
            ProductColumnIdentifier.PRODUCT_NAME_SWEDISH -> "xlsx_bulk_uploader.product_name_header_swedish"
            ProductColumnIdentifier.PRODUCT_NAME_DANISH -> "xlsx_bulk_uploader.product_name_header_danish"
            ProductColumnIdentifier.PRODUCT_NAME_POLISH -> "xlsx_bulk_uploader.product_name_header_polish"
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
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.product_name_valid_values",
                mapOf("maxLength" to productNameMaxLengthResolver.maxLength(brandToken)),
            ),
            mandatoryOrOptionalText = mandatoryOrOptionalText,
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.product_name")
                .withExamplePrefix(stringTranslator),
        )
    }

    private fun getDescription(identifier: ColumnIdentifier): String {
        val key = when (identifier) {
            ProductColumnIdentifier.PRODUCT_NAME_ENGLISH -> "xlsx_bulk_uploader.product_name_description_english"
            ProductColumnIdentifier.PRODUCT_NAME_FRENCH -> "xlsx_bulk_uploader.product_name_description_french"
            ProductColumnIdentifier.PRODUCT_NAME_GERMAN -> "xlsx_bulk_uploader.product_name_description_german"
            ProductColumnIdentifier.PRODUCT_NAME_ITALIAN -> "xlsx_bulk_uploader.product_name_description_italian"
            ProductColumnIdentifier.PRODUCT_NAME_SPANISH -> "xlsx_bulk_uploader.product_name_description_spanish"
            ProductColumnIdentifier.PRODUCT_NAME_DUTCH -> "xlsx_bulk_uploader.product_name_description_dutch"
            ProductColumnIdentifier.PRODUCT_NAME_PORTUGUESE -> "xlsx_bulk_uploader.product_name_description_portuguese"
            ProductColumnIdentifier.PRODUCT_NAME_SWEDISH -> "xlsx_bulk_uploader.product_name_description_swedish"
            ProductColumnIdentifier.PRODUCT_NAME_DANISH -> "xlsx_bulk_uploader.product_name_description_danish"
            ProductColumnIdentifier.PRODUCT_NAME_POLISH -> "xlsx_bulk_uploader.product_name_description_polish"
            else -> throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
        }

        return stringTranslator.get(key)
    }

    private fun getLocaleKeyFromColumnIdentifier(identifier: ColumnIdentifier): LocaleKey {
        return when (identifier) {
            ProductColumnIdentifier.PRODUCT_NAME_ENGLISH -> LocaleKey.ENGLISH
            ProductColumnIdentifier.PRODUCT_NAME_FRENCH -> LocaleKey.FRENCH
            ProductColumnIdentifier.PRODUCT_NAME_GERMAN -> LocaleKey.GERMAN
            ProductColumnIdentifier.PRODUCT_NAME_ITALIAN -> LocaleKey.ITALIAN
            ProductColumnIdentifier.PRODUCT_NAME_SPANISH -> LocaleKey.SPANISH
            ProductColumnIdentifier.PRODUCT_NAME_DUTCH -> LocaleKey.DUTCH
            ProductColumnIdentifier.PRODUCT_NAME_PORTUGUESE -> LocaleKey.PORTUGUESE
            ProductColumnIdentifier.PRODUCT_NAME_SWEDISH -> LocaleKey.SWEDISH
            ProductColumnIdentifier.PRODUCT_NAME_DANISH -> LocaleKey.DANISH
            ProductColumnIdentifier.PRODUCT_NAME_POLISH -> LocaleKey.POLISH
            else -> throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
        }
    }

    private fun getDecorator(identifier: ColumnIdentifier): (ProductOrOptionData.(String) -> Unit) {
        val localeKey = getLocaleKeyFromColumnIdentifier(identifier)

        // Set the un-translated name if the column locale is the same as the brand's primary locale
        if (localeKey.hasSameLanguageAs(localeKeyProvider.get())) {
            return { this.name = it }
        }
        return { value ->
            this.addOrUpdateProductTranslationOverride(
                InternalTranslationOverride(
                    fieldName = Product.TranslatableField.NAME.name,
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
            return { it.name }
        }
        return { option ->
            option.getProductTranslationOverride(
                fieldName = Product.TranslatableField.NAME.name,
                localeKey = localeKey,
            )?.value
        }
    }
}
