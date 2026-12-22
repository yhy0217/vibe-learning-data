// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.persistence.WriteSession
import com.faire.proto.data.Product

/**
 * Executed when a product's lifecycle state changes at the Hibernate level.
 */
interface ProductLifecycleStateChangeListener {
    /**
     * Called before changing the state of [dbProduct] to [newState].
     */
    fun beforeStateChange(
        session: WriteSession,
        dbProduct: DbBackendProduct,
        oldState: Product.LifecycleState,
        newState: Product.LifecycleState,
    ) = Unit

    /**
     * Called after the [dbProduct] has been soft-deleted.
     */
    fun onProductDeleted(session: WriteSession, dbProduct: DbBackendProduct) = Unit

    /*
     * Called after the [dbProductOption] has been soft-deleted.
     */
    fun onProductOptionDeleted(session: WriteSession, dbProductOption: DbBackendProductOption) = Unit

    /**
     * Called after the [dbProduct] has been changed to PUBLISHED from a non-PUBLISHED state.
     */
    fun onProductFirstPublished(session: WriteSession, dbProduct: DbBackendProduct) = Unit
}
