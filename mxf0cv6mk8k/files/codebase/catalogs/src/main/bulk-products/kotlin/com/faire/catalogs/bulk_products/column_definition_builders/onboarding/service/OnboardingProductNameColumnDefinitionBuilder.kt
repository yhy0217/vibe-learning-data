package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.REQUIRED_HEADER_TEXT_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties.SMALL_COLUMN_WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.settings.ProductNameMaxLengthResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableStringColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

@Singleton
internal class OnboardingProductNameColumnDefinitionBuilder @Inject constructor(
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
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
        return EditableStringColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.product_name_header"),
            identifier = identifier,
            width = SMALL_COLUMN_WIDTH,
            maxValueLength = productNameMaxLengthResolver.maxLength(
                brandToken ?: brandTokenProvider.getIfInScope()?.getOrNull(),
            ),
            overrideHeaderColor = REQUIRED_HEADER_COLOR,
            overrideMandatoryOptionalTextColor = REQUIRED_HEADER_TEXT_COLOR,
            decorator = { this.name = it },
            writeFunction = { it.name },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.description.product_name"),
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.product_name_valid_values",
                mapOf("maxLength" to productNameMaxLengthResolver.maxLength(brandToken)),
            ),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.required"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
            exampleText = stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.example.product_name")
                .withExamplePrefix(stringTranslator),
        )
    }
}
