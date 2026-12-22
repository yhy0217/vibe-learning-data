package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.CUSTOMIZATION_GROUP_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CustomLeadTimeColumnDefinitionBuilder @Inject constructor() : UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData>? = buildColumnDefinition(identifier, columnIndex, brandToken = null)

    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
        brandToken: Token<BRAND>?,
    ): ColumnDefinition<ProductOrOptionData>? {
        val displayName = stringTranslator.get("xlsx_bulk_uploader.custom_lead_time_header")
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = displayName,
            identifier = identifier,
            width = PostActivationLinesheetStyleProperties.headerFitWidth(displayName),
            overrideHeaderColor = CUSTOMIZATION_GROUP_COLOR,
            values = CustomLeadTimeRange.entries.map { label(it) },
            writeFunction = { data -> data.customLeadTimeRange?.let { label(it) } },
            decorator = { this.customLeadTimeRange = rangeFromLabel(it) },
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues = ColumnDefinitionSheetValues(
        descriptionText = stringTranslator.get("xlsx_bulk_uploader.custom_lead_time_description"),
        validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
        mandatoryOrOptionalText = stringTranslator.get("xlsx_bulk_uploader.optional_custom_lead_time_subheader"),
        canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
    )

    private fun label(range: CustomLeadTimeRange): String {
        if (range.usesOpenEndedLabel) {
            return stringTranslator.get(
                "xlsx_bulk_uploader.custom_lead_time_range_open_ended",
                mapOf("lowerBoundDays" to range.lowerBoundDays.toString()),
            )
        }
        return stringTranslator.get(
            "xlsx_bulk_uploader.custom_lead_time_range",
            mapOf(
                "lowerBoundDays" to range.lowerBoundDays.toString(),
                "upperBoundDays" to range.upperBoundDays.toString(),
            ),
        )
    }

    private fun rangeFromLabel(label: String): CustomLeadTimeRange? =
        CustomLeadTimeRange.entries.firstOrNull { label(it).equals(label, ignoreCase = true) }
}
