package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.column_definition_builders.base.service.MeasurementUnitColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnIdentifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PostActivationMeasurementUnitColumnDefinitionBuilder @Inject constructor() :
    MeasurementUnitColumnDefinitionBuilder(
        PostActivationLinesheetStyleProperties.SMALL_COLUMN_WIDTH,
        PostActivationLinesheetStyleProperties.PRODUCT_OPTION_GROUP_COLOR,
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
            // post-activation (bulk upload) does not support example text
            exampleText = null,
        )
    }

    private fun getMandatoryOrOptionalText(identifier: ColumnIdentifier): String {
        return when (identifier) {
            ITEM_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.item_weight_unit_subheader")
            CASE_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_weight_unit_subheader")
            CASE_PACKAGE_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_package_weight_unit_subheader")
            PACKAGED_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.packaged_weight_unit_subheader")
            ITEM_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.item_dimensions_unit_subheader")
            CASE_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_dimensions_unit_subheader")
            CASE_PACKAGE_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_package_dimensions_unit_subheader")
            PACKAGED_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.packaged_dimensions_unit_subheader")
            else -> throwIllegalColumnIdentifier()
        }
    }

    private fun getDescriptionText(columnIdentifier: ColumnIdentifier): String {
        return when (columnIdentifier) {
            ITEM_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.item_weight_unit_description")
            ITEM_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.item_dimensions_unit_description")
            CASE_PACKAGE_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_package_weight_unit_description")
            PACKAGED_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.packaged_weight_unit_description")
            CASE_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_weight_unit_description")
            CASE_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_dimensions_unit_description")
            CASE_PACKAGE_DIMENSIONS_UNIT -> stringTranslator.get(
                "xlsx_bulk_uploader.case_package_dimensions_unit_description",
            )
            PACKAGED_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.packaged_dimensions_unit_description")
            else -> throwIllegalColumnIdentifier()
        }
    }
}
