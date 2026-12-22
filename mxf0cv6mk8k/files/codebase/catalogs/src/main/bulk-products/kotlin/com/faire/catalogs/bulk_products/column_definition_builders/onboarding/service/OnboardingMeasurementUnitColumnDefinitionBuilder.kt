package com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.column_definition_builders.base.service.MeasurementUnitColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.column_definition_builders.onboarding.service.OnboardingLinesheetStyleProperties
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnboardingMeasurementUnitColumnDefinitionBuilder @Inject constructor() :
    MeasurementUnitColumnDefinitionBuilder(
        OnboardingLinesheetStyleProperties.NORMAL_COLUMN_WIDTH,
        OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_COLOR,
        OnboardingLinesheetStyleProperties.OPTIONAL_HEADER_TEXT_COLOR,
    ) {
    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        return ColumnDefinitionSheetValues(
            descriptionText = getDescriptionText(identifier),
            validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
            mandatoryOrOptionalText = getMandatoryOrOptionalText(identifier),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
            exampleText = getExampleText(identifier),
        )
    }

    private fun getDescriptionText(identifier: ColumnIdentifier): String {
        return when (identifier) {
            ITEM_WEIGHT_UNIT, CASE_WEIGHT_UNIT, CASE_PACKAGE_WEIGHT_UNIT, PACKAGED_WEIGHT_UNIT,
            -> stringTranslator.get(
                "xlsx_bulk_uploader.vbs_v2.headers.description.weight_unit",
            )
            ITEM_DIMENSIONS_UNIT, CASE_DIMENSIONS_UNIT, CASE_PACKAGE_DIMENSIONS_UNIT, PACKAGED_DIMENSIONS_UNIT,
            -> stringTranslator.get(
                "xlsx_bulk_uploader.vbs_v2.headers.description.dimensions_unit",
            )
            else -> throwIllegalColumnIdentifier()
        }
    }

    private fun getExampleText(identifier: ColumnIdentifier): String {
        return when (identifier) {
            ITEM_WEIGHT_UNIT -> bulkUploaderLocalizedStrings.getExampleWithText("kg")
            ITEM_DIMENSIONS_UNIT -> bulkUploaderLocalizedStrings.getExampleWithText("cm")
            CASE_WEIGHT_UNIT, CASE_PACKAGE_WEIGHT_UNIT, PACKAGED_WEIGHT_UNIT,
            -> bulkUploaderLocalizedStrings.getExampleWithText("lb")
            CASE_DIMENSIONS_UNIT, CASE_PACKAGE_DIMENSIONS_UNIT, PACKAGED_DIMENSIONS_UNIT,
            -> bulkUploaderLocalizedStrings.getExampleWithText("in")
            else -> throwIllegalColumnIdentifier()
        }
    }

    private fun getMandatoryOrOptionalText(identifier: ColumnIdentifier): String {
        return when (identifier) {
            ITEM_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.item_weight_unit")
            CASE_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.case_weight_unit")
            CASE_PACKAGE_WEIGHT_UNIT ->
                stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.case_package_weight_unit")
            PACKAGED_WEIGHT_UNIT ->
                stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.packaged_weight_unit")
            ITEM_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.item_dimensions_unit")
            CASE_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.case_dimensions_unit")
            CASE_PACKAGE_DIMENSIONS_UNIT ->
                stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.case_package_dimensions_unit")
            PACKAGED_DIMENSIONS_UNIT ->
                stringTranslator.get("xlsx_bulk_uploader.vbs_v2.headers.requirement.packaged_dimensions_unit")
            else -> throwIllegalColumnIdentifier()
        }
    }
}
