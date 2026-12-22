package com.faire.catalogs.bulk_products.column_definition_builders.base.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_PACKAGE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.column_definition_builders.service.FilterableColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.BrandMeasurementUnitSystem
import com.faire.catalogs.bulk_products.service.BrandMeasurementUnitSystem.CurrentBrandMeasurementUnitSystem
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.protos.asHumanReadableShorthand
import com.faire.persistence.Transactor
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.xlsx.colors.XlsxColorType
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnHeaderColor
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import com.faire.xlsx.columns.filters.ExportColumnFilters
import jakarta.inject.Inject
import misk.scope.ActionScoped

/**
 * Column definition builder that should be used for weight and dimensions related columns
 *
 * The builder explicitly only uses centimetres and inches for [DistanceUnit] related columns based on existing
 * product design
 *
 * See [DistanceUnit.isStandardForBulkProductUpload]
 */
internal abstract class MeasurementUnitColumnDefinitionBuilder protected constructor(
    private val columnWidth: Int,
    private val overrideHeaderColor: ColumnHeaderColor,
    private val overrideMandatoryOptionalTextColor: XlsxColorType? = null,
) : FilterableColumnDefinitionBuilder<ProductOrOptionData>() {

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScopedCurrentBrandMeasurementUnitSystemProvider:
        ActionScoped<CurrentBrandMeasurementUnitSystem>

    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        exportColumnFilters: ExportColumnFilters?,
    ): ColumnDefinition<ProductOrOptionData> {
        val brandMeasurementUnitSystem = getBrandMeasurementUnitSystem(exportColumnFilters?.brandToken)

        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = getColumnDisplayName(identifier),
            identifier = identifier,
            width = columnWidth,
            overrideHeaderColor = overrideHeaderColor,
            overrideMandatoryOptionalTextColor = overrideMandatoryOptionalTextColor,
            values = getValues(identifier, brandMeasurementUnitSystem),
            writeFunction = getWriteFunction(identifier),
            decorator = getDecorator(identifier),
            stringTranslator = stringTranslator,
        )
    }

    private fun getBrandMeasurementUnitSystem(brandToken: Token<BRAND>?): BrandMeasurementUnitSystem {
        if (brandToken == null) return BrandMeasurementUnitSystem.METRIC

        val currentBrandMeasurementUnitSystem = actionScopedCurrentBrandMeasurementUnitSystemProvider.get()

        if (currentBrandMeasurementUnitSystem.brandMeasurementUnitSystem == null) {
            val brandBasedIn = transactor.callReplicaReadOnly { session ->
                BrandQueries.findByTokenOrNull(session, brandToken)?.basedIn
            }

            currentBrandMeasurementUnitSystem.brandMeasurementUnitSystem = BrandMeasurementUnitSystem.ofCountry(brandBasedIn)
        }

        return currentBrandMeasurementUnitSystem.brandMeasurementUnitSystem!!
    }

    private fun getColumnDisplayName(columnIdentifier: ColumnIdentifier): String {
        return when (columnIdentifier) {
            ITEM_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.item_weight_unit_header")
            ITEM_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.item_dimensions_unit_header")
            CASE_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_weight_unit_header")
            CASE_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_dimensions_unit_header")
            CASE_PACKAGE_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_package_weight_unit_header")
            CASE_PACKAGE_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.case_package_dimensions_unit_header")
            PACKAGED_WEIGHT_UNIT -> stringTranslator.get("xlsx_bulk_uploader.packaged_weight_unit_header")
            PACKAGED_DIMENSIONS_UNIT -> stringTranslator.get("xlsx_bulk_uploader.packaged_dimensions_unit_header")
            else -> throwIllegalColumnIdentifier()
        }
    }

    private fun getValues(
        columnIdentifier: ColumnIdentifier,
        brandMeasurementUnitSystem: BrandMeasurementUnitSystem,
    ): List<String> {
        return when (columnIdentifier) {
            ITEM_WEIGHT_UNIT, CASE_WEIGHT_UNIT, CASE_PACKAGE_WEIGHT_UNIT, PACKAGED_WEIGHT_UNIT,
            -> brandMeasurementUnitSystem
                .massUnitsInDefaultOrder()
                .mapNotNull { it.asHumanReadableShorthand() }
            ITEM_DIMENSIONS_UNIT, CASE_DIMENSIONS_UNIT, CASE_PACKAGE_DIMENSIONS_UNIT, PACKAGED_DIMENSIONS_UNIT,
            -> brandMeasurementUnitSystem
                .distanceUnitsInDefaultOrder()
                .mapNotNull { it.asHumanReadableShorthand() }
            else -> throwIllegalColumnIdentifier()
        }
    }

    private fun getWriteFunction(columnIdentifier: ColumnIdentifier): (ProductOrOptionData) -> String? {
        return when (columnIdentifier) {
            ITEM_WEIGHT_UNIT -> { data -> data.itemWeightUnit?.asHumanReadableShorthand() }
            ITEM_DIMENSIONS_UNIT -> { data -> data.itemDistanceUnit?.asHumanReadableShorthand() }
            CASE_WEIGHT_UNIT, CASE_PACKAGE_WEIGHT_UNIT, PACKAGED_WEIGHT_UNIT -> {
                    data ->
                data.caseWeightUnit?.asHumanReadableShorthand()
            }
            CASE_DIMENSIONS_UNIT, CASE_PACKAGE_DIMENSIONS_UNIT, PACKAGED_DIMENSIONS_UNIT -> {
                    data ->
                data.caseDistanceUnit?.asHumanReadableShorthand()
            }
            else -> throwIllegalColumnIdentifier()
        }
    }

    private fun getDecorator(columnIdentifier: ColumnIdentifier): ProductOrOptionData.(String) -> Unit {
        return when (columnIdentifier) {
            ITEM_WEIGHT_UNIT -> { textValue -> this.itemWeightUnit = textValue.trim().toMassUnit() }
            ITEM_DIMENSIONS_UNIT -> { textValue -> this.itemDistanceUnit = textValue.trim().toDistanceUnit() }
            CASE_WEIGHT_UNIT, CASE_PACKAGE_WEIGHT_UNIT, PACKAGED_WEIGHT_UNIT -> {
                    textValue ->
                this.caseWeightUnit = textValue.trim().toMassUnit()
            }
            CASE_DIMENSIONS_UNIT, CASE_PACKAGE_DIMENSIONS_UNIT, PACKAGED_DIMENSIONS_UNIT -> {
                    textValue ->
                this.caseDistanceUnit = textValue.trim().toDistanceUnit()
            }
            else -> throwIllegalColumnIdentifier()
        }
    }

    protected fun throwIllegalColumnIdentifier(): Nothing {
        throw IllegalStateException("Illegal identifier for this column definition builder, check map binding")
    }
}

private fun String.toMassUnit(): MassUnit? {
    return when (this) {
        "kg" -> MassUnit.KILOGRAMS
        "g" -> MassUnit.GRAMS
        "lb" -> MassUnit.POUNDS
        "oz" -> MassUnit.OUNCES
        else -> null
    }
}

private fun String.toDistanceUnit(): DistanceUnit? {
    return when (this) {
        "cm" -> DistanceUnit.CENTIMETERS
        "in" -> DistanceUnit.INCHES
        else -> null
    }
}

private fun BrandMeasurementUnitSystem.massUnitsInDefaultOrder(): List<MassUnit> {
    return when (this) {
        BrandMeasurementUnitSystem.METRIC -> listOf(MassUnit.KILOGRAMS, MassUnit.GRAMS, MassUnit.POUNDS, MassUnit.OUNCES)
        BrandMeasurementUnitSystem.IMPERIAL -> listOf(MassUnit.POUNDS, MassUnit.OUNCES, MassUnit.KILOGRAMS, MassUnit.GRAMS)
    }
}

// DistanceUnits returned should be kept in-line with [DistanceUnit.isStandardForBulkProductUpload]
private fun BrandMeasurementUnitSystem.distanceUnitsInDefaultOrder(): List<DistanceUnit> {
    return when (this) {
        BrandMeasurementUnitSystem.METRIC -> listOf(DistanceUnit.CENTIMETERS, DistanceUnit.INCHES)
        BrandMeasurementUnitSystem.IMPERIAL -> listOf(DistanceUnit.INCHES, DistanceUnit.CENTIMETERS)
    }
}
