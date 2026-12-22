package com.faire.shop_integration.backfill

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField

private const val FIELD_DELIMITER = ","

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal object ContentSyncFieldsParser {
    fun parseContentSyncFields(rawFields: String?): Set<ContentSyncField>? {
        val fieldNames = rawFields?.split(FIELD_DELIMITER)?.map { it.trim() }?.filter { it.isNotEmpty() }
        if (fieldNames.isNullOrEmpty()) {
            return null
        }
        return fieldNames.mapTo(mutableSetOf()) { fieldName ->
            requireNotNull(ContentSyncField.entries.find { it.name.equals(fieldName, ignoreCase = true) }) {
                "Unknown content sync field: $fieldName"
            }
        }
    }
}
