@file:TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)

package com.faire.catalogs.brand_product_tags.service

import com.faire.api.requireRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

internal object BrandProductTagCountValidator {
    fun requireWithinLimit(tagNames: List<String>, maxTagsPerProduct: Int) {
        requireRequest(tagNames.size <= maxTagsPerProduct) {
            "Cannot specify more than $maxTagsPerProduct tags"
        }
    }
}
