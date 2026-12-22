package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductVariationMap

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object DuplicateVariationValuesDetector {
    fun findDuplicatedVariationEntry(variationMap: ProductVariationMap?): ProductVariationMap.Entry? {
        return variationMap?.entries?.firstOrNull { entry ->
            val values = entry.values.ifEmpty { entry.entryValues.mapNotNull { it.value_ } }
            val normalizedValues = values.map { it.trim().lowercase() }
            normalizedValues.size != normalizedValues.toSet().size
        }
    }
}
