@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.products.sale_state.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.catalogs.products.entities.EntityUpdateStatus
import com.faire.catalogs.products.entities.ProductUpdateStatus
import com.faire.catalogs.products.service.ProductOrderabilityCalculator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Recomputes product sale state and orderability together.
 *
 * Option-level sale and lifecycle changes must update both product roll-ups. Running sale state
 * alone can leave `isPreorderable`, `expectedShipDate`, and `expectedShipWindowDays` out of sync
 * with the options. Callers should go through this helper rather than
 * [ProductSaleStateManager.recomputeProductSaleState] alone.
 *
 * After sale state runs, orderability is recomputed only for non-custom, non-deleted products that
 * are either [DRAFT] or [PUBLISHED] and not [NOT_FOR_SALE]. Unpublished, soft-deleted, and delisted
 * (`PUBLISHED` + `NOT_FOR_SALE`) products skip that pass on purpose:
 * [ProductOrderabilityCalculator.maybeRecomputeProductOrderabilityFields] only considers published,
 * non-paused preorder options, and with none it clears the product's expected ship fields. Paths
 * that used to update sale state only (delist, price-violation) must not wipe those fields for
 * products that are not sellable.
 */
@Singleton
class ProductSaleAndOrderabilityRecomputer @Inject internal constructor(
    private val productSaleStateManager: ProductSaleStateManager,
    private val productOrderabilityCalculator: ProductOrderabilityCalculator,
) {
    /**
     * [prepackItems] is passed to [ProductSaleStateManager.recomputeProductSaleState], which documents what to pass.
     */
    fun recompute(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        shouldNotifyBackInStock: Boolean,
        prepackItems: List<PrepackItemOfProduct>? = null,
    ): ProductUpdateStatus {
        val saleStateStatus = productSaleStateManager.recomputeProductSaleState(
            session = session,
            dbProduct = dbProduct,
            shouldNotifyBackInStock = shouldNotifyBackInStock,
            prepackItems = prepackItems,
        )
        val lifecycleState = dbProduct.states.lifecycleState
        val isDraft = lifecycleState == DRAFT
        val isPublishedForSale = lifecycleState == PUBLISHED && dbProduct.states.state != NOT_FOR_SALE
        val shouldRecomputeOrderability = !dbProduct.isCustom &&
            !dbProduct.states.isDeleted &&
            (isDraft || isPublishedForSale)
        if (!shouldRecomputeOrderability) {
            return saleStateStatus
        }
        return EntityUpdateStatus.merge(
            saleStateStatus,
            productOrderabilityCalculator.maybeRecomputeProductOrderabilityFields(session, dbProduct),
        )
    }
}
