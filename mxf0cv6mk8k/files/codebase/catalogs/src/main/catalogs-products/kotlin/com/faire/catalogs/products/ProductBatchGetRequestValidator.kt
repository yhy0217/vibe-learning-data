package com.faire.catalogs.products

import com.faire.api.requireRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private const val MAX_PRODUCT_TOKENS = 100

@TagProductArea(ProductArea.PRODUCTS_API)
internal object ProductBatchGetRequestValidator {
    fun requireProductTokensWithinLimit(productTokens: List<String>) {
        requireRequest(productTokens.size <= MAX_PRODUCT_TOKENS) {
            "Cannot specify more than $MAX_PRODUCT_TOKENS productTokens"
        }
    }
}
