@file:TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)

package com.faire.catalogs.brand_product_tags.service

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

internal object BrandProductTagNameValidator {
    const val MAX_BRAND_PRODUCT_TAG_NAME_LENGTH = 20

    fun requireValidNames(tagNames: Iterable<String>) {
        for (tagName in tagNames) {
            requireRequestNotNullOrBlank(tagName) {
                "Tag name must not be blank or null"
            }

            requireRequest(tagName.length <= MAX_BRAND_PRODUCT_TAG_NAME_LENGTH) {
                "Tag name must be less than or equal to $MAX_BRAND_PRODUCT_TAG_NAME_LENGTH characters"
            }
        }
    }
}
