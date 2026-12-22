package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_INPUT_REQUIRED
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOMIZATION_MOQ
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_FIELD_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.CustomizationColumnLabels
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationFieldType.DROPDOWN
import com.faire.catalogs.bulk_products.service.CustomizationFieldType.FILE
import com.faire.catalogs.bulk_products.service.CustomizationFieldType.TEXT
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumn
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.CustomizationGroupField
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.CHAR_LIMIT
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.NAME
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.OPTIONS
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.money.isPositiveAmount
import com.faire.core.protos.activeCustomizationsV2
import com.faire.localization.StringTranslator
import com.faire.product.CustomizationFieldsSettings.MAX_ACTIVE_CUSTOMIZATION_FIELDS
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICES
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICE_CHARS
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val ERROR_PREFIX = "xlsx_bulk_uploader.error."

@Singleton
internal class CustomizationFieldsValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val labels: CustomizationColumnLabels,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(VALIDATION_ONLY, BULK_UPLOADER)

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean = true

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean {
        val data = productOrOptionDataRows.first().productOrOptionData
        val customizable = data.hasCustomization == true
        val filled = filledGroups(data)
        val hasCustomizationFields = customizable && filled.isNotEmpty()
        val errors = buildList {
            if (data.customLeadTimeRange != null && !hasCustomizationFields) add(leadTimeWithoutCustomizationError())
            if (customizable) addAll(customizationErrors(data, filled))
        }
        for (error in errors) { logger.logRowErrors(productOrOptionDataRows, error) }
        if (errors.isNotEmpty()) return false

        val warning = if (customizable) nativeAppWarning(filled) else null
        if (warning != null) {
            for (row in productOrOptionDataRows) { logger.logRowWarning(row, warning) }
        }
        return true
    }

    private fun leadTimeWithoutCustomizationError(): BulkImportError {
        return stringTranslator.getError(
            "${ERROR_PREFIX}custom_lead_time_requires_customization",
            mapOf(
                "leadTimeHeader" to stringTranslator.get("xlsx_bulk_uploader.custom_lead_time_header"),
                "customizableHeader" to stringTranslator.get("xlsx_bulk_uploader.customizable_header"),
            ),
        ).copy(columnIdentifier = CUSTOM_LEAD_TIME.name)
    }

    private fun customizationErrors(
        data: ProductOrOptionData,
        filled: List<IndexedValue<CustomizationGroupData>>,
    ): List<BulkImportError> {
        return buildList {
            if (data.hasLegacyCustomizationConflict()) add(legacyConflictError())
            if (filled.isEmpty()) add(fieldsMissingError())
            fieldCountError(filled)?.let { add(it) }
            for ((groupIndex, group) in filled) { addAll(groupErrors(data, groupIndex, group)) }
            legacyCharLimitError(data)?.let { add(it) }
            addAll(duplicateNameErrors(filled))
            requiredWithChargeError(data)?.let { add(it) }
            requiredMoqMismatchError(data)?.let { add(it) }
            moqNotMultipleOfCaseSizeError(data)?.let { add(it) }
        }
    }

    private fun requiredMoqMismatchError(data: ProductOrOptionData): BulkImportError? {
        if (data.customizationInputRequired != true || data.customizationMOQ == null) return null
        val customizationMoq = data.resolvedCustomizationMinOrderQuantity(required = true) ?: return null
        val requiredMoq = data.defaultCustomizationMinOrderQuantity(required = true) ?: return null
        if (customizationMoq == requiredMoq) return null
        if (data.isOpenSizing()) {
            return stringTranslator.getError(
                "${ERROR_PREFIX}customization_required_moq_open_sizing",
                mapOf("moqHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_moq_header")),
            ).copy(columnIdentifier = CUSTOMIZATION_MOQ.name)
        }
        return stringTranslator.getError(
            "${ERROR_PREFIX}customization_required_moq_mismatch",
            mapOf(
                "moqHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_moq_header"),
                "productMoqHeader" to stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
                "requiredHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_input_required_header"),
            ),
        ).copy(columnIdentifier = CUSTOMIZATION_MOQ.name)
    }

    private fun moqNotMultipleOfCaseSizeError(data: ProductOrOptionData): BulkImportError? {
        val customizationMoq = data.resolvedCustomizationMinOrderQuantity(
            required = data.isCustomizationRequired(exportedView(data)),
        ) ?: return null
        val caseSize = data.caseQuantity ?: return null
        if (caseSize <= 1 || customizationMoq % caseSize == 0L) return null
        if (data.keepsStoredCustomizationMoqAndCaseSize(customizationMoq)) return null
        return stringTranslator.getError(
            "${ERROR_PREFIX}customization_moq_not_multiple_of_case_size",
            mapOf(
                "moqHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_moq_header"),
                "caseSizeHeader" to stringTranslator.get("xlsx_bulk_uploader.case_size_header"),
                "caseSize" to caseSize.toString(),
            ),
        ).copy(columnIdentifier = CUSTOMIZATION_MOQ.name)
    }

    private fun exportedView(data: ProductOrOptionData): ProductCustomizationsV2? =
        data.existingProduct?.activeCustomizationsV2()

    private fun fieldsMissingError(): BulkImportError {
        val firstNameColumn = CustomizationGroupColumn(groupIndex = 0, field = NAME)
        return stringTranslator.getError(
            "${ERROR_PREFIX}customization_fields_missing",
            mapOf(
                "customizableHeader" to stringTranslator.get("xlsx_bulk_uploader.customizable_header"),
                "yes" to stringTranslator.get("xlsx_bulk_uploader.editable_boolean_column.true_value"),
                "no" to stringTranslator.get("xlsx_bulk_uploader.editable_boolean_column.false_value"),
                "firstNameHeader" to labels.header(firstNameColumn),
            ),
        ).copy(columnIdentifier = CustomizationGroupColumns.identifierFor(firstNameColumn).name)
    }

    private fun filledGroups(data: ProductOrOptionData): List<IndexedValue<CustomizationGroupData>> {
        val legacyGroupOne = hasLegacyInstructions(data) || data.customizationInputLimit != null
        return data.customizationGroups.withIndex().filter { (groupIndex, group) ->
            !group.isBlank() || (groupIndex == 0 && legacyGroupOne)
        }
    }

    private fun hasLegacyInstructions(data: ProductOrOptionData): Boolean =
        !data.customizationInstructions.isNullOrBlank()

    private fun legacyCharLimitError(data: ProductOrOptionData): BulkImportError? {
        val legacyCharLimit = data.customizationInputLimit ?: return null
        val firstGroup = data.customizationGroups.first()
        if (firstGroup.charLimit != null || legacyCharLimit in 1..CUSTOMIZATION_CHAR_LIMIT_MAX) return null
        if (data.keepsStoredCharLimit(firstGroup.name, legacyCharLimit)) return null
        return stringTranslator.getError(
            "${ERROR_PREFIX}customization_char_limit_out_of_range",
            mapOf(
                "header" to stringTranslator.get("xlsx_bulk_uploader.customization_input_limit_header"),
                "maxCharLimit" to CUSTOMIZATION_CHAR_LIMIT_MAX.toString(),
            ),
        ).copy(columnIdentifier = CUSTOMIZATION_INPUT_LIMIT.name)
    }

    private fun fieldCountError(filled: List<IndexedValue<CustomizationGroupData>>): BulkImportError? {
        val maxFields = settings.get(MAX_ACTIVE_CUSTOMIZATION_FIELDS)
        if (filled.size > maxFields) {
            return stringTranslator.getError("${ERROR_PREFIX}customization_too_many_fields", mapOf("maxFields" to maxFields))
        }
        return null
    }

    private fun groupErrors(
        data: ProductOrOptionData,
        groupIndex: Int,
        group: CustomizationGroupData,
    ): List<BulkImportError> {
        val type = group.type ?: TEXT
        val options = group.options.orEmpty()
        val dropdownType = mapOf("dropdownType" to labels.typeLabel(DROPDOWN))
        return buildList {
            val name = group.name
            if (name != null && name.length > CUSTOMIZATION_FIELD_NAME_MAX_LENGTH && !data.keepsStoredName(name, type)) {
                add(
                    groupError(
                        "customization_name_too_long",
                        groupIndex,
                        NAME,
                        mapOf("maxChars" to CUSTOMIZATION_FIELD_NAME_MAX_LENGTH),
                    ),
                )
            }
            if (name.isNullOrBlank()) add(groupError("customization_name_missing", groupIndex, NAME))
            when {
                type == DROPDOWN && options.isEmpty() ->
                    add(groupError("customization_options_missing", groupIndex, OPTIONS, dropdownType))
                type == DROPDOWN -> addAll(optionErrors(groupIndex, options))
                options.isNotEmpty() ->
                    add(groupError("customization_options_not_allowed", groupIndex, OPTIONS, dropdownType))
            }
            val charLimit = group.charLimit
            when {
                charLimit == null -> Unit
                type != TEXT -> add(
                    groupError(
                        "customization_char_limit_not_allowed",
                        groupIndex,
                        CHAR_LIMIT,
                        mapOf("textType" to labels.typeLabel(TEXT)),
                    ),
                )
                charLimit in 1..CUSTOMIZATION_CHAR_LIMIT_MAX -> Unit
                data.keepsStoredCharLimit(group.name, charLimit) -> Unit
                else -> add(
                    groupError(
                        "customization_char_limit_out_of_range",
                        groupIndex,
                        CHAR_LIMIT,
                        mapOf("maxCharLimit" to CUSTOMIZATION_CHAR_LIMIT_MAX.toString()),
                    ),
                )
            }
        }
    }

    private fun optionErrors(groupIndex: Int, options: List<String>): List<BulkImportError> {
        val maxOptions = settings.get(MAX_LIST_CUSTOMIZATION_CHOICES)
        val maxOptionLength = settings.get(MAX_LIST_CUSTOMIZATION_CHOICE_CHARS)
        val trimmedOptions = options.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        return buildList {
            if (options.size > maxOptions) {
                add(groupError("customization_too_many_options", groupIndex, OPTIONS, mapOf("maxOptions" to maxOptions)))
            }
            if (trimmedOptions.any { it.length > maxOptionLength }) {
                add(
                    groupError(
                        "customization_option_too_long",
                        groupIndex,
                        OPTIONS,
                        mapOf("maxOptionLength" to maxOptionLength),
                    ),
                )
            }
            if (trimmedOptions.distinct().size != trimmedOptions.size) {
                add(groupError("customization_duplicate_options", groupIndex, OPTIONS))
            }
        }
    }

    private fun duplicateNameErrors(filled: List<IndexedValue<CustomizationGroupData>>): List<BulkImportError> {
        return filled.asSequence()
            .mapNotNull { it.value.name?.trim()?.ifBlank { null } }
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
            .map { name ->
                stringTranslator.getError("${ERROR_PREFIX}customization_duplicate_names", mapOf("name" to name))
            }
    }

    private fun requiredWithChargeError(data: ProductOrOptionData): BulkImportError? {
        if (data.customizationInputRequired != true) return null
        val charges = listOfNotNull(
            data.customizationCharge,
            data.canadianCustomizationCharge,
            data.ukCustomizationCharge,
            data.euCustomizationCharge,
            data.australianCustomizationCharge,
            data.mexicanCustomizationCharge,
        )
        if (charges.none { it.isPositiveAmount() }) return null
        return stringTranslator.getError(
            "${ERROR_PREFIX}customization_required_with_charge",
            mapOf("requiredHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_input_required_header")),
        ).copy(columnIdentifier = CUSTOMIZATION_INPUT_REQUIRED.name)
    }

    private fun nativeAppWarning(filled: List<IndexedValue<CustomizationGroupData>>): BulkImportError? {
        val usesNewTypes = filled.any { it.value.type == DROPDOWN || it.value.type == FILE }
        if (!usesNewTypes) return null
        return stringTranslator.getWarning(
            "xlsx_bulk_uploader.warning.customization_type_not_in_native_apps",
            mapOf(
                "dropdownType" to labels.typeLabel(DROPDOWN),
                "fileType" to labels.typeLabel(FILE),
            ),
        )
    }

    private fun legacyConflictError(): BulkImportError {
        return stringTranslator.getError(
            "${ERROR_PREFIX}customization_legacy_conflict",
            mapOf(
                "legacyCharLimitHeader" to stringTranslator.get("xlsx_bulk_uploader.customization_input_limit_header"),
                "groupCharLimitHeader" to labels.header(groupIndex = 0, field = CHAR_LIMIT),
            ),
        )
    }

    private fun groupError(
        keySuffix: String,
        groupIndex: Int,
        field: CustomizationGroupField,
        namedFormatArgs: Map<String, Any> = mapOf(),
    ): BulkImportError {
        val column = CustomizationGroupColumn(groupIndex = groupIndex, field = field)
        return stringTranslator.getError(
            "$ERROR_PREFIX$keySuffix",
            namedFormatArgs + ("header" to labels.header(column)),
        ).copy(columnIdentifier = CustomizationGroupColumns.identifierFor(column).name)
    }
}

private fun ProductOrOptionData.storedCustomizations(): List<ProductCustomizationV2> =
    existingProduct?.activeCustomizationsV2()?.customizations.orEmpty()

private fun ProductOrOptionData.keepsStoredName(name: String, type: CustomizationFieldType): Boolean =
    storedCustomizations().any { it.fieldName == name && CustomizationFieldType.fromProto(it.type) == type }

private fun ProductOrOptionData.keepsStoredCharLimit(name: String?, charLimit: Int): Boolean {
    return storedCustomizations().any {
        it.fieldName == name &&
            CustomizationFieldType.fromProto(it.type) == TEXT &&
            it.retailerInputMaxChars == charLimit.toLong()
    }
}

private fun ProductOrOptionData.keepsStoredCustomizationMoqAndCaseSize(customizationMoq: Long): Boolean {
    val existing = existingProduct ?: return false
    return customizationMoq == existing.customizationsV2?.minOrderQuantity &&
        caseQuantity?.toLong() == existing.unitMultiplier
}
