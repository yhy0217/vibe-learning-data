package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.GetProductPreviewResponse
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductPreview
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductPreviewService @Inject constructor(
    private val transactor: Transactor,
    private val catalogProductFetcher: CatalogProductFetcher,
    private val wireAdapter: WireAdapter,
    private val productPriceProvider: ProductPriceProvider,
) {
    fun getPreview(productToken: Token<PRODUCT>): GetProductPreviewResponse {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = catalogProductFetcher.findByTokenOrNull(session, productToken)
                ?: return@callPrimaryReadOnly GetProductPreviewResponse()

            // Only return preview for published products
            if (dbProduct.states.lifecycleState != PUBLISHED) {
                return@callPrimaryReadOnly GetProductPreviewResponse()
            }

            val product = wireAdapter.toWire(dbProduct)
            val bestImage = dbProduct.getWiredBestImage(wireAdapter)
            val maxOptionPrice = productPriceProvider.getMaxOptionPrice(product)

            GetProductPreviewResponse(
                productPreview = ProductPreview(
                    token = product.token,
                    name = product.name,
                    description = product.description,
                    bestImage = bestImage,
                    maxOptionWholesalePrice = maxOptionPrice?.wholesalePrice,
                    unavailable = false,
                ),
            )
        }
    }
}
