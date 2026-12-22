package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the per-product inventory signal fields from `DbCatalogProductInventorySignals`:
 * `inventoryStatus` and `isSellingFast`. See [InventorySignalsResolver] for the mapping rules.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductInventorySignalsCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): InventorySignalsUpdateProduct {
        val signal = ProductInventorySignalsQueries.findByTokenOrNull(session, dbProduct.token)
        return InventorySignalsResolver.resolve(
            productToken = dbProduct.token,
            inventoryStatus = signal?.inventoryStatus,
            isSellingFast = signal?.isSellingFast,
        )
    }
}

internal data class InventorySignalsUpdateProduct(
    override val token: String,
    val inventoryStatus: ProductInventoryStatus?,
    val isSellingFast: Boolean,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::inventoryStatus.name to inventoryStatus,
        IndexedProduct::isSellingFast.name to isSellingFast,
    )
}
