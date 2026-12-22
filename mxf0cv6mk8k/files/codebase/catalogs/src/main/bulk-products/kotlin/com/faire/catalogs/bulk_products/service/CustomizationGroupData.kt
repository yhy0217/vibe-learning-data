package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.Companion.CUSTOMIZATION_GROUP_COUNT
import com.faire.proto.data.ProductCustomizationV2

internal data class CustomizationGroupData(
    val name: String? = null,
    val type: CustomizationFieldType? = null,
    val options: List<String>? = null,
    val charLimit: Int? = null,
) {
    fun isBlank(): Boolean = name == null && type == null && options == null && charLimit == null

    companion object {
        fun emptyGroups(): List<CustomizationGroupData> = List(CUSTOMIZATION_GROUP_COUNT) { CustomizationGroupData() }

        fun groupsFor(activeCustomizations: List<ProductCustomizationV2>): List<CustomizationGroupData> {
            val groups = activeCustomizations.asSequence()
                .take(CUSTOMIZATION_GROUP_COUNT)
                .map { fromCustomization(it) }
                .toList()
            return groups + emptyGroups().drop(groups.size)
        }

        private fun fromCustomization(customization: ProductCustomizationV2): CustomizationGroupData {
            val type = CustomizationFieldType.fromProto(customization.type)
            return CustomizationGroupData(
                name = customization.fieldName,
                type = type,
                options = customization.allowedValues.mapNotNull { it.value_ }.ifEmpty { null },
                charLimit = customization.retailerInputMaxChars?.toInt()?.takeIf { type == CustomizationFieldType.TEXT },
            )
        }
    }
}
