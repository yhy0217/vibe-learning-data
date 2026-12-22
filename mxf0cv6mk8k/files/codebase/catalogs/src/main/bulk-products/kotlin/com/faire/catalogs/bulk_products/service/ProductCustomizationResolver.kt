package com.faire.catalogs.bulk_products.service

import com.faire.address.GeoConstraints.AUS_GEOCONSTRAINT
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.GBR_GEOCONSTRAINT
import com.faire.address.GeoConstraints.MEX_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.products.ProductCustomizationDefaults
import com.faire.core.money.CurrencyUnitConstants
import com.faire.core.money.moneyOf
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.core.protos.activeCustomizationsV2
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.geo.GeoConstraint
import com.faire.xlsx.columns.EditablePriceColumn.Companion.BLANK
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val FIRST_GROUP_INDEX = 0

@Singleton
internal class ProductCustomizationResolver @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    data class ResolvedCustomizations(
        val customizations: List<ProductCustomization>,
        val customizationsV2: ProductCustomizationsV2?,
    ) {
        companion object {
            fun v2(customizationsV2: ProductCustomizationsV2?): ResolvedCustomizations = ResolvedCustomizations(
                customizations = customizationsV2?.let { ProductCustomizationsV2Converter.v2ToV1(it) } ?: listOf(),
                customizationsV2 = customizationsV2,
            )
        }
    }

    fun resolve(
        existingProduct: Product,
        productOrOptionData: ProductOrOptionData,
    ): ResolvedCustomizations {
        val exported = existingProduct.activeCustomizationsV2()
        val required = productOrOptionData.isCustomizationRequired(exported)
        val sheet = SheetCustomizationValues.from(
            data = productOrOptionData,
            minOrderQuantity = productOrOptionData.resolvedCustomizationMinOrderQuantity(required = required),
        )
        if (sheet.charges.isEmpty() && sheet.active) {
            throw ImportException(stringTranslator.getError("xlsx_bulk_uploader.error.customization_charge_is_missing"))
        }

        val activeExistingCustomizations = exportedCustomizations(existingProduct, exported)
        return ResolvedCustomizations.v2(resolveGroupColumns(exported, activeExistingCustomizations, sheet))
    }

    private fun exportedCustomizations(
        existingProduct: Product,
        exported: ProductCustomizationsV2?,
    ): List<ProductCustomization> {
        if (exported == null) return listOf()
        val storedByToken = existingProduct.customizations.associateBy { it.token }
        return ProductCustomizationsV2Converter.v2ToV1(exported).map { exportedField ->
            exportedField.token?.let { storedByToken[it] }
                ?.copy(fieldName = exportedField.fieldName, type = exportedField.type)
                ?: exportedField
        }
    }

    private fun resolveGroupColumns(
        exported: ProductCustomizationsV2?,
        activeExistingCustomizations: List<ProductCustomization>,
        sheet: SheetCustomizationValues,
    ): ProductCustomizationsV2? {
        val resolved = resolveGroups(activeExistingCustomizations, sheet)
        val resolvedFields = resolved.fields.map { nameNewTextField(it) }
        val deactivatedFields = resolved.deactivatedCustomizations.map {
            ProductCustomizationsV2Converter.toV2Field(it).copy(active = false)
        }
        return v2Message(exported = exported, sheet = sheet, fields = resolvedFields + deactivatedFields)
    }

    private fun resolveGroups(
        activeExistingCustomizations: List<ProductCustomization>,
        sheet: SheetCustomizationValues,
    ): ResolvedGroups {
        val unmatchedCustomizations = activeExistingCustomizations.toMutableList()
        val fields = sheetGroups(activeExistingCustomizations, sheet).mapNotNull { (index, group) ->
            val type = group.type ?: CustomizationFieldType.TEXT
            val existing = takeMatching(unmatchedCustomizations, group, type)
            if (existing == null && !sheet.active) return@mapNotNull null
            val isFirstGroup = index == FIRST_GROUP_INDEX
            fieldForGroup(group, type, isFirstGroup, existing, sheet)
        }
        return ResolvedGroups(fields = fields, deactivatedCustomizations = unmatchedCustomizations)
    }

    private fun v2Message(
        exported: ProductCustomizationsV2?,
        sheet: SheetCustomizationValues,
        fields: List<ProductCustomizationV2>,
    ): ProductCustomizationsV2? {
        if (fields.isEmpty()) return null

        return ProductCustomizationsV2(
            additionalCharges = sheet.charges,
            minOrderQuantity = sheet.minOrderQuantity ?: exported?.minOrderQuantity,
            required = sheet.required ?: exported?.required,
            customizations = fields,
            instructions = sheet.instructions ?: exported?.instructions,
        )
    }

    private fun nameNewTextField(field: ProductCustomizationV2): ProductCustomizationV2 {
        val isUnnamedNewTextField =
            field.token == null && field.type == CustomizationType.TEXT && field.fieldName.isNullOrBlank()
        return if (isUnnamedNewTextField) {
            field.copy(fieldName = stringTranslator.get(ProductCustomizationDefaults.DEFAULT_FIELD_NAME_STRING_KEY))
        } else {
            field
        }
    }

    private fun sheetGroups(
        activeExistingCustomizations: List<ProductCustomization>,
        sheet: SheetCustomizationValues,
    ): List<IndexedValue<CustomizationGroupData>> {
        val filledGroups = sheet.groups.withIndex().filter { !it.value.isBlank() }
        val isNewLegacyStyleField = activeExistingCustomizations.isEmpty() && sheet.active && sheet.instructions != null
        return when {
            filledGroups.isNotEmpty() -> filledGroups
            isNewLegacyStyleField -> listOf(IndexedValue(FIRST_GROUP_INDEX, sheet.groups[FIRST_GROUP_INDEX]))
            else -> listOf()
        }
    }

    // A sheet never carries customization tokens, so a group is matched to an existing field only when both the
    // name and the type are unchanged. Anything else (a rename, a type change) creates a new field and the old one
    // is deactivated by the caller, so an edit can never change what a retailer's existing cart selection refers to.
    // Each existing field is consumed at most once so two groups cannot claim the same stored field.
    private fun takeMatching(
        unmatchedCustomizations: MutableList<ProductCustomization>,
        group: CustomizationGroupData,
        type: CustomizationFieldType,
    ): ProductCustomization? {
        val match = unmatchedCustomizations.firstOrNull {
            it.fieldName == group.name && CustomizationFieldType.fromProto(it.type) == type
        } ?: return null
        unmatchedCustomizations.remove(match)
        return match
    }

    private fun fieldForGroup(
        group: CustomizationGroupData,
        type: CustomizationFieldType,
        isFirstGroup: Boolean,
        existing: ProductCustomization?,
        sheet: SheetCustomizationValues,
    ): ProductCustomizationV2 {
        val typeFields = typeSpecificFields(
            type = type,
            group = group,
            existing = existing,
            charLimit = if (isFirstGroup) sheet.groupOneCharLimit else group.charLimit,
        )
        return ProductCustomizationV2(
            token = existing?.token,
            type = type.protoType,
            retailerInputMaxChars = typeFields.retailerInputMaxChars,
            active = sheet.active,
            fieldName = group.name,
            allowedValues = typeFields.allowedValues,
            acceptedFileTypes = typeFields.acceptedFileTypes,
        )
    }

    // Only TEXT fields let the sheet set a char limit, but catalogs stores retailerInputMaxChars as a non-null
    // column with a default for every type. DROPDOWN and FILE fields keep the stored value so an unchanged row
    // compares equal in ChangedRowsDetector instead of being rewritten on every upload.
    private fun typeSpecificFields(
        type: CustomizationFieldType,
        group: CustomizationGroupData,
        existing: ProductCustomization?,
        charLimit: Int?,
    ): TypeSpecificFields = when (type) {
        CustomizationFieldType.TEXT -> TypeSpecificFields(
            retailerInputMaxChars = textCharLimit(charLimit, existing),
        )
        CustomizationFieldType.DROPDOWN -> TypeSpecificFields(
            retailerInputMaxChars = existing?.retailerInputMaxChars,
            allowedValues = resolveAllowedValues(group.options, existing),
        )
        CustomizationFieldType.FILE -> TypeSpecificFields(
            retailerInputMaxChars = existing?.retailerInputMaxChars,
            acceptedFileTypes = existing?.takeIf { it.type == CustomizationType.IMAGE }?.acceptedFileTypes
                ?: ProductCustomizationDefaults.DEFAULT_ACCEPTED_FILE_TYPES,
        )
    }

    private fun textCharLimit(sheetCharLimit: Int?, existing: ProductCustomization?): Long? = when {
        sheetCharLimit != null -> sheetCharLimit.toLong()
        existing != null -> existing.retailerInputMaxChars
        else -> CUSTOMIZATION_CHAR_LIMIT_MAX.toLong()
    }

    private fun resolveAllowedValues(
        options: List<String>?,
        existing: ProductCustomization?,
    ): List<ProductCustomizationAllowedValue> {
        val existingValues = existing?.allowedValues.orEmpty()
        if (options == null) return existingValues
        return options.map { option ->
            existingValues.firstOrNull { it.value_ == option } ?: ProductCustomizationAllowedValue(value_ = option)
        }
    }

    private class TypeSpecificFields(
        val retailerInputMaxChars: Long?,
        val allowedValues: List<ProductCustomizationAllowedValue> = listOf(),
        val acceptedFileTypes: List<String> = listOf(),
    )

    private class ResolvedGroups(
        val fields: List<ProductCustomizationV2>,
        val deactivatedCustomizations: List<ProductCustomization>,
    )

    private class SheetCustomizationValues(
        val active: Boolean,
        val charges: List<ProductCustomizationAdditionalCharge>,
        val instructions: String?,
        val groupOneCharLimit: Int?,
        val minOrderQuantity: Long?,
        val required: Boolean?,
        val groups: List<CustomizationGroupData>,
    ) {
        companion object {
            fun from(
                data: ProductOrOptionData,
                minOrderQuantity: Long?,
            ): SheetCustomizationValues {
                val active = data.hasCustomization == true
                return SheetCustomizationValues(
                    active = active,
                    charges = chargesForAllGeoConstraints(
                        data = data,
                        defaultsBlankChargesToZero = active,
                    ),
                    instructions = data.customizationInstructions,
                    groupOneCharLimit = data.customizationGroupOneCharLimit(),
                    minOrderQuantity = minOrderQuantity,
                    required = data.customizationInputRequired,
                    groups = data.customizationGroups,
                )
            }

            private fun chargesForAllGeoConstraints(
                data: ProductOrOptionData,
                defaultsBlankChargesToZero: Boolean,
            ): List<ProductCustomizationAdditionalCharge> {
                val cells = chargeCells(data)
                val filledCharges = cells.mapNotNull { cell ->
                    cell.value?.takeIf { it != BLANK }?.let { cell.chargeOf(it) }
                }
                if (filledCharges.isNotEmpty() || !defaultsBlankChargesToZero) return filledCharges
                return cells.filter { it.value != null }.map { it.chargeOf(moneyOf(0L, it.currencyUnit)) }
            }

            private fun chargeCells(data: ProductOrOptionData): List<ChargeCell> = listOf(
                ChargeCell(data.customizationCharge, USA_GEOCONSTRAINT, CurrencyUnit.USD),
                ChargeCell(data.canadianCustomizationCharge, CAN_GEOCONSTRAINT, CurrencyUnit.CAD),
                ChargeCell(data.ukCustomizationCharge, GBR_GEOCONSTRAINT, CurrencyUnit.GBP),
                ChargeCell(data.euCustomizationCharge, EU_GEOCONSTRAINT, CurrencyUnit.EUR),
                ChargeCell(data.australianCustomizationCharge, AUS_GEOCONSTRAINT, CurrencyUnit.AUD),
                ChargeCell(data.mexicanCustomizationCharge, MEX_GEOCONSTRAINT, CurrencyUnitConstants.MXN),
            )
        }
    }

    private class ChargeCell(
        val value: FaireMoney?,
        val geoConstraint: GeoConstraint,
        val currencyUnit: CurrencyUnit,
    ) {
        fun chargeOf(charge: FaireMoney): ProductCustomizationAdditionalCharge =
            ProductCustomizationAdditionalCharge(geoConstraint = geoConstraint, additionalCharge = charge)
    }
}
