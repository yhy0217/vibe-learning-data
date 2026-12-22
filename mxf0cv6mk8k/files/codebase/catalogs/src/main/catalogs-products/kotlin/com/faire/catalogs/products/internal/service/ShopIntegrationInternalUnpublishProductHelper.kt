package com.faire.catalogs.products.internal.service

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUnpublishProductResponse
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)

/**
 * Provides an API-layer helper for implementing the [ShopIntegrationInternalUnpublishProductAction].
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
@Singleton
internal class ShopIntegrationInternalUnpublishProductHelper @Inject constructor(
    private val productLifecycleStateManager: ProductLifecycleStateManager,
    private val productFetcher: CatalogProductFetcher,
    private val transactor: Transactor,
) {
    fun unpublishProduct(
        request: InternalUnpublishProductRequest,
    ): InternalUnpublishProductResponse {
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken is required."
        }

        val isProductPublished = transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, productToken)
            dbProduct.states.isPublished
        }

        // Only unpublish if the product is in published state.
        if (isProductPublished) {
            productLifecycleStateManager.unpublish(
                productToken = productToken,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
        } else {
            logger.warn("Product is not published [productToken: $productToken], skipping unpublishing.")
        }

        return InternalUnpublishProductResponse()
    }
}
