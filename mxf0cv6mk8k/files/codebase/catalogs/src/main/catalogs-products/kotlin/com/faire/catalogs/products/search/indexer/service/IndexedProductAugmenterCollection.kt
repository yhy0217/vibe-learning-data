package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Applies every [IndexedProductAugmenter] to a batch of products, producing the fully enriched
 * [IndexedProduct]s for the create/update index path.
 *
 * Must be called OUTSIDE a transaction: standalone augmenters (e.g. the DynamoDB badge read) are
 * disallowed inside one, and DB-backed augmenters open their own read session.
 *
 * Augmenters are injected as a [Set], so the order they run in is not contractual. Each augmenter
 * MUST enrich a disjoint set of fields and MUST NOT depend on another augmenter's output. If a
 * future augmenter needs a value another produces, add explicit ordering rather than relying on
 * set-iteration order.
 */
internal interface IndexedProductAugmenterCollection {
    fun augment(products: List<IndexedProduct>): List<IndexedProduct>
}

@Singleton
internal class RealIndexedProductAugmenterCollection @Inject constructor(
    private val augmenters: Set<@JvmSuppressWildcards IndexedProductAugmenter>,
) : IndexedProductAugmenterCollection {
    override fun augment(products: List<IndexedProduct>): List<IndexedProduct> {
        return augmenters.fold(products) { enriched, augmenter -> augmenter.augment(enriched) }
    }
}
