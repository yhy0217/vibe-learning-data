package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.SMALL_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.AttributeColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.EditableProductAttributeColumn
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.xlsx.columns.ColumnIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnboardingAttributeColumnDefinitionBuilder @Inject constructor(
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val attributeTokenLookupProvider: AttributeColumnIdentifierToAttributeTokenLookupProvider,
) : UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): EditableProductAttributeColumn? {
        return AttributeColumnDefinitionBuilder.getAttributeColumnDefinition(
            columnIdentifier = identifier,
            columnIndex = columnIndex,
            widthOverride = SMALL_COLUMN_WIDTH,
            overrideHeaderColor = OPTIONAL_HEADER_COLOR,
            overrideHeaderTextColor = OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_TEXT_COLOR,
            stringTranslator = stringTranslator,
            taxonomyLoader = taxonomyLoader,
            attributeTokenLookupProvider = attributeTokenLookupProvider,
            columnFilters = null,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return when (identifier) {
            ProductColumnIdentifier.CARE_INSTRUCTIONS -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.care_instructions")
                    .withExamplePrefix(stringTranslator),
            )

            ProductColumnIdentifier.SEASON -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.season")
                    .withExamplePrefix(stringTranslator),
            )

            ProductColumnIdentifier.PRIMARY_OCCASION -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.occasion")
                    .withExamplePrefix(stringTranslator),
            )

            ProductColumnIdentifier.SECONDARY_OCCASION -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.secondary_occasion")
                    .withExamplePrefix(stringTranslator),
            )

            ProductColumnIdentifier.PRIMARY_AESTHETIC -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.aesthetic")
                    .withExamplePrefix(stringTranslator),
            )

            ProductColumnIdentifier.SECONDARY_AESTHETIC -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.secondary_aesthetic")
                    .withExamplePrefix(stringTranslator),
            )

            ProductColumnIdentifier.PRIMARY_FIT -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.fit")
                    .withExamplePrefix(stringTranslator),
            )

            ProductColumnIdentifier.SECONDARY_FIT -> ColumnDefinitionSheetValues(
                descriptionText = "",
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_apparel_subheader"),
                canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
                exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.secondary_fit")
                    .withExamplePrefix(stringTranslator),
            )

            else -> throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
        }
    }
}
