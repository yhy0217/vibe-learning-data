package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product

/**
 * Executed when a product's lifecycle state changes at the Hibernate level.
 */
interface CatalogsProductLifecycleStateChangeListener {
    /**
     * Called before changing the state of [dbProduct] to [newState].
     */
    fun beforeStateChange(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        oldState: Product.LifecycleState,
        newState: Product.LifecycleState,
    ) = Unit

    /**
     * Called after the [dbProduct] has been soft-deleted.
     */
    fun onProductDeleted(session: WriteSession, dbProduct: DbCatalogProduct) = Unit

    /*
     * Called after the [dbProductOption] has been soft-deleted.
     */
    fun onProductOptionDeleted(session: WriteSession, dbProductOption: DbCatalogProductOption) = Unit

    /**
     * Called after the [dbProduct] has been changed to PUBLISHED from a non-PUBLISHED state
     * for the first time (i.e. firstPurchasableAt was previously null).
     */
    fun onProductFirstPublished(session: WriteSession, dbProduct: DbCatalogProduct) = Unit

    /**
     * Called after the [dbProduct] has been changed to PUBLISHED from a non-PUBLISHED state,
     * including re-publishes (e.g. unpublished -> published).
     */
    fun onProductPublished(session: WriteSession, dbProduct: DbCatalogProduct) = Unit
}
