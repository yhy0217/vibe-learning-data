package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.CHAR_LIMIT
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.NAME
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.OPTIONS
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.TYPE
import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CustomizationColumnLabels @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun header(column: CustomizationGroupColumn): String {
        val key = when (column.field) {
            NAME -> "xlsx_bulk_uploader.customization_name_header"
            TYPE -> "xlsx_bulk_uploader.customization_type_header"
            OPTIONS -> "xlsx_bulk_uploader.customization_options_header"
            CHAR_LIMIT -> "xlsx_bulk_uploader.customization_char_limit_header"
        }
        return stringTranslator.get(key, mapOf("groupNumber" to column.groupNumber.toString()))
    }

    fun header(groupIndex: Int, field: CustomizationGroupField): String =
        header(CustomizationGroupColumn(groupIndex = groupIndex, field = field))

    fun typeLabel(type: CustomizationFieldType): String = stringTranslator.get(type.labelKey)

    fun legacyTypeLabel(type: CustomizationFieldType): String = stringTranslator.get(type.legacyLabelKey)
}
