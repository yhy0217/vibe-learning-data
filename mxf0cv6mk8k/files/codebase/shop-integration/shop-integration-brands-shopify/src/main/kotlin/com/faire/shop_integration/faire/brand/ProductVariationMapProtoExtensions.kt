@file:TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)

package com.faire.shop_integration.faire.brand

import com.faire.common.filterNotNullKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductVariationMap

internal fun ProductVariationMap.getProductVariationsOrderMap(): Map<String, Int> {
    return entries.withIndex().associate { it.value.name to it.index }.filterNotNullKeys()
}
