package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType

internal enum class CustomizationFieldType(
    val labelKey: String,
    val legacyLabelKey: String,
    val protoType: CustomizationType,
) {
    TEXT(
        labelKey = "xlsx_bulk_uploader.customization_type.text_input",
        legacyLabelKey = "xlsx_bulk_uploader.customization_type.text",
        protoType = CustomizationType.TEXT,
    ),
    DROPDOWN(
        labelKey = "xlsx_bulk_uploader.customization_type.list_of_options",
        legacyLabelKey = "xlsx_bulk_uploader.customization_type.dropdown",
        protoType = CustomizationType.LIST,
    ),
    FILE(
        labelKey = "xlsx_bulk_uploader.customization_type.file_upload",
        legacyLabelKey = "xlsx_bulk_uploader.customization_type.file",
        protoType = CustomizationType.IMAGE,
    ),
    ;

    companion object {
        fun fromProto(protoType: CustomizationType?): CustomizationFieldType? =
            entries.singleOrNull { it.protoType == protoType }
    }
}
