package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.WIDTH
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.product.ProductPhysicalMeasurementsConstraints.MAX_VALUE_EXCLUSIVE
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableDecimalColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PostActivationMeasurementValueColumnDefinitionBuilder @Inject constructor() :
    UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        val columnDisplayName = getColumnDisplayName(identifier)
        val columnWidth = getColumnWidth(identifier)
        val (columnDecorator, columnWriteFunction) = getColumnDecoratorAndWriteFunction(identifier)

        return EditableDecimalColumn(
            columnIndex = columnIndex,
            displayName = columnDisplayName,
            identifier = identifier,
            width = columnWidth,
            overrideMandatoryOptionalTextColor = null,
            overrideHeaderColor = PostActivationLinesheetStyleProperties.PRODUCT_OPTION_GROUP_COLOR,
            decorator = columnDecorator,
            writeFunction = columnWriteFunction,
            stringTranslator = stringTranslator,
            maxValueExclusive = MAX_VALUE_EXCLUSIVE,
            negativeValuesAllowed = false,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val descriptionText = getColumnDescription(identifier)
        val exampleText = getExampleText(identifier)

        return ColumnDefinitionSheetValues(
            descriptionText = descriptionText,
            validValuesText = stringTranslator.get(
                "xlsx_bulk_uploader.positive_decimal_valid_value",
                bulkUploaderLocalizedStrings.getSampleWeightOrDimensionsNumber(),
            ),
            mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_subheader"),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_may_differ"),
            exampleText = exampleText,
        )
    }

    private fun getColumnDisplayName(
        identifier: ColumnIdentifier,
    ): String {
        return when (identifier) {
            WEIGHT -> stringTranslator.get(
                "xlsx_bulk_uploader.weight_header",
            )
            LENGTH -> stringTranslator.get("xlsx_bulk_uploader.length_header")
            WIDTH -> stringTranslator.get("xlsx_bulk_uploader.width_header")
            HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.height_header")
            ITEM_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.item_weight_header")
            ITEM_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.item_length_header")
            ITEM_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.item_width_header")
            ITEM_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.item_height_header")
            CASE_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_weight_header")
            CASE_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.case_length_header")
            CASE_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.case_width_header")
            CASE_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_height_header")
            CASE_PACKAGE_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_package_weight_header")
            CASE_PACKAGE_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.case_package_length_header")
            CASE_PACKAGE_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.case_package_width_header")
            CASE_PACKAGE_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_package_height_header")
            PACKAGED_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.packaged_weight_header")
            PACKAGED_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.packaged_length_header")
            PACKAGED_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.packaged_width_header")
            PACKAGED_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.packaged_height_header")
            else -> throwIllegalIdentifier()
        }
    }

    private fun getColumnWidth(
        identifier: ColumnIdentifier,
    ): Int {
        return when (identifier) {
            WEIGHT,
            LENGTH,
            WIDTH,
            HEIGHT,
            ITEM_WEIGHT,
            ITEM_LENGTH,
            ITEM_WIDTH,
            ITEM_HEIGHT,
            CASE_WEIGHT,
            CASE_LENGTH,
            CASE_WIDTH,
            CASE_HEIGHT,
            -> 10
            CASE_PACKAGE_WEIGHT,
            CASE_PACKAGE_LENGTH,
            CASE_PACKAGE_WIDTH,
            CASE_PACKAGE_HEIGHT,
            -> 18
            PACKAGED_WEIGHT,
            PACKAGED_LENGTH,
            PACKAGED_WIDTH,
            PACKAGED_HEIGHT,
            -> 15
            else -> throwIllegalIdentifier()
        }
    }

    private fun getColumnDecoratorAndWriteFunction(
        identifier: ColumnIdentifier,
    ): Pair<ProductOrOptionData.(Double?) -> Unit, (ProductOrOptionData) -> Double?> {
        return when (identifier) {
            WEIGHT -> Pair({ value: Double? -> this.weightInPounds = value }, { it.weightInPounds })
            LENGTH -> Pair({ value: Double? -> this.lengthInInches = value }, { it.lengthInInches })
            HEIGHT -> Pair({ value: Double? -> this.heightInInches = value }, { it.heightInInches })
            WIDTH -> Pair({ value: Double? -> this.widthInInches = value }, { it.widthInInches })
            ITEM_WEIGHT -> Pair({ value: Double? -> this.itemWeight = value }, { it.itemWeight })
            ITEM_LENGTH -> Pair({ value: Double? -> this.itemLength = value }, { it.itemLength })
            ITEM_HEIGHT -> Pair({ value: Double? -> this.itemHeight = value }, { it.itemHeight })
            ITEM_WIDTH -> Pair({ value: Double? -> this.itemWidth = value }, { it.itemWidth })
            CASE_WEIGHT -> Pair({ value: Double? -> applyCaseWeight(value, CASE_WEIGHT) }, { it.caseWeight })
            CASE_PACKAGE_WEIGHT ->
                Pair({ value: Double? -> applyCaseWeight(value, CASE_PACKAGE_WEIGHT) }, { it.caseWeight })
            PACKAGED_WEIGHT -> Pair({ value: Double? -> applyCaseWeight(value, PACKAGED_WEIGHT) }, { it.caseWeight })
            CASE_LENGTH -> Pair({ value: Double? -> applyCaseLength(value, CASE_LENGTH) }, { it.caseLength })
            CASE_PACKAGE_LENGTH ->
                Pair({ value: Double? -> applyCaseLength(value, CASE_PACKAGE_LENGTH) }, { it.caseLength })
            PACKAGED_LENGTH -> Pair({ value: Double? -> applyCaseLength(value, PACKAGED_LENGTH) }, { it.caseLength })
            CASE_HEIGHT -> Pair({ value: Double? -> applyCaseHeight(value, CASE_HEIGHT) }, { it.caseHeight })
            CASE_PACKAGE_HEIGHT ->
                Pair({ value: Double? -> applyCaseHeight(value, CASE_PACKAGE_HEIGHT) }, { it.caseHeight })
            PACKAGED_HEIGHT -> Pair({ value: Double? -> applyCaseHeight(value, PACKAGED_HEIGHT) }, { it.caseHeight })
            CASE_WIDTH -> Pair({ value: Double? -> applyCaseWidth(value, CASE_WIDTH) }, { it.caseWidth })
            CASE_PACKAGE_WIDTH -> Pair({ value: Double? -> applyCaseWidth(value, CASE_PACKAGE_WIDTH) }, { it.caseWidth })
            PACKAGED_WIDTH -> Pair({ value: Double? -> applyCaseWidth(value, PACKAGED_WIDTH) }, { it.caseWidth })
            else -> throwIllegalIdentifier()
        }
    }

    private fun getColumnDescription(
        identifier: ColumnIdentifier,
    ): String {
        return when (identifier) {
            WEIGHT -> stringTranslator.get(
                "xlsx_bulk_uploader.weight_description",
            )
            LENGTH -> stringTranslator.get("xlsx_bulk_uploader.length_description")
            HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.height_description")
            WIDTH -> stringTranslator.get("xlsx_bulk_uploader.width_description")
            ITEM_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.item_weight_description")
            ITEM_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.item_length_description")
            ITEM_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.item_width_description")
            ITEM_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.item_height_description")
            CASE_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_weight_description")
            CASE_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.case_length_description")
            CASE_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_height_description")
            CASE_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.case_width_description")
            CASE_PACKAGE_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_package_weight_description")
            CASE_PACKAGE_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.case_package_length_description")
            CASE_PACKAGE_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.case_package_width_description")
            CASE_PACKAGE_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.case_package_height_description")
            PACKAGED_WEIGHT -> stringTranslator.get("xlsx_bulk_uploader.packaged_weight_description")
            PACKAGED_LENGTH -> stringTranslator.get("xlsx_bulk_uploader.packaged_length_description")
            PACKAGED_WIDTH -> stringTranslator.get("xlsx_bulk_uploader.packaged_width_description")
            PACKAGED_HEIGHT -> stringTranslator.get("xlsx_bulk_uploader.packaged_height_description")
            else -> throwIllegalIdentifier()
        }
    }

    private fun getExampleText(
        identifier: ColumnIdentifier,
    ): String? {
        return when (identifier) {
            LENGTH, HEIGHT, WIDTH, WEIGHT -> null
            ITEM_WEIGHT -> bulkUploaderLocalizedStrings.getExampleWithText("0.5")
            ITEM_LENGTH, ITEM_HEIGHT, ITEM_WIDTH -> bulkUploaderLocalizedStrings.getExampleWithText("12")
            CASE_WEIGHT, CASE_LENGTH, CASE_HEIGHT, CASE_WIDTH, CASE_PACKAGE_WEIGHT, CASE_PACKAGE_LENGTH, CASE_PACKAGE_HEIGHT,
            CASE_PACKAGE_WIDTH, PACKAGED_WEIGHT, PACKAGED_LENGTH, PACKAGED_HEIGHT, PACKAGED_WIDTH,
            -> bulkUploaderLocalizedStrings.getExampleWithText("30")
            else -> throwIllegalIdentifier()
        }
    }

    private fun throwIllegalIdentifier(): Nothing {
        throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
    }
}
