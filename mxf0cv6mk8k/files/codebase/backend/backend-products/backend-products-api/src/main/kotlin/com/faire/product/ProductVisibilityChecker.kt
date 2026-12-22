// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.BRAND_REVIEWS)

package com.faire.product

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductVisibilityChecker @Inject internal constructor(
    private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
) {
    /**
     * Throws [com.faire.api.NotFoundException] unless the current session may read data for [productToken], so that
     * endpoints keyed off a product token cannot be used to enumerate data for products that are not published.
     *
     * A published product is visible to every session. Anything else — never published, unpublished, or deleted — is
     * visible only to the brand that owns it and to Faire employees.
     *
     * The product state is read from the read replica rather than [ProductsCache], which may be out-of-date, so the
     * check is as fresh as the replica the reviews themselves are read from.
     */
    fun checkProductVisibleToCurrentSession(productToken: Token<PRODUCT>) {
        val productState = transactor.callReplicaReadOnly { session ->
            ProductQueries.getProductState(session = session, productToken = productToken)
        } ?: throw notFound(productToken)
        if (productState.lifecycleState == Product.LifecycleState.PUBLISHED) {
            return
        }

        val sessionData = sessionDataProvider.get() ?: throw notFound(productToken)
        if (!sessionData.isEmployee && sessionData.brandOrEditAsBrandToken != productState.brandToken) {
            throw notFound(productToken)
        }
    }
}
