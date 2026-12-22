@file:TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

package com.faire.catalogs.products.internal.service

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.InternalCreateProductResponse
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource.Companion.SHOP_INTEGRATION_SOURCE
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides an API-layer helper for
 * implementing the [ShopIntegrationInternalCreateProductAction].
 */
@Singleton
internal class ShopIntegrationCreateProductHelper @Inject constructor(
    private val createInternalProductRequestValidator: CreateInternalProductRequestValidator,
    private val shopIntegrationProductsService: ShopIntegrationProductsService,
) {
    fun createProduct(
        request: InternalCreateProductRequest,
    ): InternalCreateProductResponse {
        val brandToken = requireNotNull(request.brandToken?.toValidatedToken<BRAND>()) { "brandToken" }
        val createProduct = requireNotNull(request.product) { "product" }

        createInternalProductRequestValidator.validateCreateInternalProductRequest(request)

        val internalProduct = shopIntegrationProductsService.findExistingProductByIdempotenceToken(
            brandToken = brandToken,
            idempotenceToken = createProduct.idempotenceToken!!,
        ) ?: shopIntegrationProductsService.createProduct(
            brandToken = brandToken,
            product = createProduct,
            source = SHOP_INTEGRATION_SOURCE,
        )

        return InternalCreateProductResponse(
            product = internalProduct,
        )
    }
}
