package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object BrandCatalogImportFailureAggregator {
    /**
     * Collapses the failures from pushing several products to Faire into a single [ApiFailure]:
     * the shared reason when every failure agrees, otherwise [ApiFailureReason.INTERNAL_SERVER_ERROR];
     * and every distinct message, joined by newline.
     */
    fun aggregate(failures: Iterable<ApiFailure>): ApiFailure {
        val reason = failures.mapToSet { it.reason }.singleOrNull() ?: ApiFailureReason.INTERNAL_SERVER_ERROR
        val message = failures.mapToSet { it.message }.joinToString(separator = "\n")
        return ApiFailure(reason = reason, message = message)
    }
}
