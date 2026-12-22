package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_CHAR_LIMIT_MAX
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_FIELD_NAME_MAX_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_OPTIONS_DELIMITER
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.CUSTOMIZATION_GROUP_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.CustomizationColumnLabels
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumn
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.CHAR_LIMIT
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.NAME
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.OPTIONS
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.TYPE
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.products.ProductCustomizationDefaults
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICES
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICE_CHARS
import com.faire.settings.Settings
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import com.faire.xlsx.columns.EditableDelimiterSeparatedStringValueColumn
import com.faire.xlsx.columns.EditableIntegerColumn
import com.faire.xlsx.columns.EditableStringColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.TreeMap

@Singleton
internal class CustomizationGroupColumnDefinitionBuilder @Inject constructor(
    private val settings: Settings,
    private val labels: CustomizationColumnLabels,
) : UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData>? = buildColumnDefinition(identifier, columnIndex, brandToken = null)

    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        brandToken: Token<BRAND>?,
    ): ColumnDefinition<ProductOrOptionData>? {
        val column = groupColumn(identifier)
        val groupIndex = column.groupIndex
        val displayName = labels.header(column)
        val width = PostActivationLinesheetStyleProperties.headerFitWidth(displayName)
        return when (column.field) {
            NAME -> EditableStringColumn(
                columnIndex = columnIndex,
                displayName = displayName,
                identifier = identifier,
                width = width,
                overrideHeaderColor = CUSTOMIZATION_GROUP_COLOR,
                decorator = { updateCustomizationGroup(groupIndex) { copy(name = it.ifBlank { null }) } },
                writeFunction = { it.customizationGroups[groupIndex].name },
                stringTranslator = stringTranslator,
            )

            TYPE -> EditableConstrainedStringValueColumn(
                columnIndex = columnIndex,
                displayName = displayName,
                identifier = identifier,
                width = width,
                overrideHeaderColor = CUSTOMIZATION_GROUP_COLOR,
                values = CustomizationFieldType.entries.map { typeLabel(it) },
                legacyValuesMapping = CustomizationFieldType.entries.associateTo(
                    TreeMap(String.CASE_INSENSITIVE_ORDER),
                ) { labels.legacyTypeLabel(it) to typeLabel(it) },
                writeFunction = { data -> data.customizationGroups[groupIndex].type?.let { typeLabel(it) } },
                decorator = { label -> updateCustomizationGroup(groupIndex) { copy(type = typeFromLabel(label)) } },
                stringTranslator = stringTranslator,
            )

            OPTIONS -> EditableDelimiterSeparatedStringValueColumn(
                columnIndex = columnIndex,
                displayName = displayName,
                identifier = identifier,
                width = width,
                overrideHeaderColor = CUSTOMIZATION_GROUP_COLOR,
                decorator = { updateCustomizationGroup(groupIndex) { copy(options = it.ifEmpty { null }) } },
                delimiter = CUSTOMIZATION_OPTIONS_DELIMITER,
                writeFunction = { it.customizationGroups[groupIndex].options.orEmpty() },
            )

            CHAR_LIMIT -> EditableIntegerColumn(
                columnIndex = columnIndex,
                displayName = displayName,
                identifier = identifier,
                width = width,
                overrideHeaderColor = CUSTOMIZATION_GROUP_COLOR,
                decorator = { applyCustomizationGroupCharLimit(groupIndex, it) },
                writeFunction = { it.customizationGroups[groupIndex].charLimit },
                stringTranslator = stringTranslator,
            )
        }
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val column = groupColumn(identifier)
        val groupNumber = mapOf("groupNumber" to column.groupNumber.toString())
        val typeHeader = mapOf("typeHeader" to labels.header(groupIndex = column.groupIndex, field = TYPE))
        val textType = mapOf("textType" to typeLabel(CustomizationFieldType.TEXT))
        val dropdownType = mapOf("dropdownType" to typeLabel(CustomizationFieldType.DROPDOWN))
        val canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same")
        return when (column.field) {
            NAME -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get("xlsx_bulk_uploader.customization_name_description", groupNumber),
                validValuesText = stringTranslator.get(
                    "xlsx_bulk_uploader.customization_name_valid_values",
                    mapOf("maxLength" to CUSTOMIZATION_FIELD_NAME_MAX_LENGTH.toString()),
                ),
                mandatoryOrOptionalText = if (column.groupIndex == 0) {
                    stringTranslator.get("xlsx_bulk_uploader.mandatory_customization_name_subheader", groupNumber)
                } else {
                    stringTranslator.get("xlsx_bulk_uploader.mandatory_if_group_filled_subheader", groupNumber)
                },
                canDifferAcrossOptionsText = canDifferAcrossOptionsText,
            )

            TYPE -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get(
                    "xlsx_bulk_uploader.customization_type_description",
                    groupNumber + textType + dropdownType + mapOf(
                        "fileType" to typeLabel(CustomizationFieldType.FILE),
                        "fileTypes" to ProductCustomizationDefaults.DEFAULT_ACCEPTED_FILE_TYPES.joinToString(),
                        "optionsHeader" to labels.header(groupIndex = column.groupIndex, field = OPTIONS),
                        "charLimitHeader" to labels.header(groupIndex = column.groupIndex, field = CHAR_LIMIT),
                    ),
                ),
                validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.optional_customization_type_subheader",
                    textType,
                ),
                canDifferAcrossOptionsText = canDifferAcrossOptionsText,
            )

            OPTIONS -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get(
                    "xlsx_bulk_uploader.customization_options_description",
                    typeHeader + dropdownType,
                ),
                validValuesText = stringTranslator.get(
                    "xlsx_bulk_uploader.customization_options_valid_values",
                    mapOf(
                        "maxOptions" to settings.get(MAX_LIST_CUSTOMIZATION_CHOICES).toString(),
                        "maxOptionLength" to settings.get(MAX_LIST_CUSTOMIZATION_CHOICE_CHARS).toString(),
                    ),
                ),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.mandatory_dropdown_customization_subheader",
                    dropdownType,
                ),
                canDifferAcrossOptionsText = canDifferAcrossOptionsText,
            )

            CHAR_LIMIT -> ColumnDefinitionSheetValues(
                descriptionText = stringTranslator.get(
                    "xlsx_bulk_uploader.customization_char_limit_description",
                    typeHeader + textType,
                ),
                validValuesText = stringTranslator.get(
                    "xlsx_bulk_uploader.customization_char_limit_valid_values",
                    mapOf("maxCharLimit" to CUSTOMIZATION_CHAR_LIMIT_MAX.toString()),
                ),
                mandatoryOrOptionalText = stringTranslator.get(
                    "xlsx_bulk_uploader.mandatory_text_customization_subheader",
                    textType + mapOf("defaultCharLimit" to CUSTOMIZATION_CHAR_LIMIT_MAX.toString()),
                ),
                canDifferAcrossOptionsText = canDifferAcrossOptionsText,
            )
        }
    }

    private fun groupColumn(identifier: ColumnIdentifier): CustomizationGroupColumn =
        CustomizationGroupColumns.columnFor(identifier)
            ?: error("Programmer error: $identifier is not a customization group column")

    private fun typeLabel(type: CustomizationFieldType): String = labels.typeLabel(type)

    private fun typeFromLabel(label: String): CustomizationFieldType? =
        CustomizationFieldType.entries.firstOrNull { typeLabel(it).equals(label, ignoreCase = true) }
}
