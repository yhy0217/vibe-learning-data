package com.faire.catalogs.products.search.query.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.proto.data.Product

/**
 * Wire-deserialization target for projecting the inventory-signal fields off [com.faire.catalogs.products.search.schemas.service.IndexedProduct]
 * ES hits in [CatalogsIndexedProductsSearchHelper.fetchProductsWithSignalsAndBackfill].
 *
 * Field names match [com.faire.catalogs.products.search.schemas.service.IndexedProduct] so the Wire adapter's auto-derivation
 * (`ElasticsearchHitsSearchRequest.getFieldNamesForDocument`) picks them up.
 *
 * The four eligibility fields ([lifecycleState], [state], [allowSalesWhenOutOfStock], [preorderable]) are projected
 * alongside the three signal fields so [com.faire.catalogs.products.service.ProductSignalsBuilder] can apply the same
 * predicate that the `LOW_STOCK` / `SELLING_FAST` filter chips apply in Elasticsearch, keeping chip count = badge count.
 */
internal data class IndexedProductSignalsHit(
    val inventoryStatus: ProductInventoryStatus? = null,
    val isSellingFast: Boolean = false,
    val totalAvailableQuantity: Long? = null,
    val lifecycleState: Product.LifecycleState? = null,
    val state: Product.State? = null,
    val allowSalesWhenOutOfStock: Boolean = false,
    val preorderable: Boolean = false,
)
