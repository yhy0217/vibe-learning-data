package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Service-layer class to manage the set of images attached to a product.
 */
@Singleton
internal class ProductImageManager @Inject internal constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
) {
    fun removeProductImage(productToken: Token<PRODUCT>, imageToken: Token<IMAGE>) {
        transactor.callPrimary { session ->
            val dbProduct = productFetcher.findByToken(session, productToken)

            val dbRemainingImages = dbProduct.images.filter { it.token != imageToken }

            if (dbRemainingImages.size == dbProduct.images.size) {
                throw notFound(imageToken)
            }
            if (dbRemainingImages.isEmpty() && dbProduct.states.lifecycleState == Product.LifecycleState.PUBLISHED) {
                throw badRequest("Cannot remove a published product's only image.")
            }

            dbProduct.setImages(dbRemainingImages)
        }
    }
}
