package com.faire.catalogs.products.search.indexer

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.product.ProductCreationSource

/**
 * The mode of the index refresh request.
 * This is used to differentiate between synchronous and asynchronous calls.
 */
enum class IndexRefreshMode {
    SYNC,
    ASYNC,
}

/**
 * Seam for refreshing the brand-facing product search index.
 *
 * It lives in `catalogs-product-search` — below the calculator pipeline and `IndexedProduct` — so lower modules
 * such as `catalogs-inventory` can trigger a refresh without depending on `catalogs-products`, which also breaks
 * the circular dependency between the `catalogs` and `catalogs-migrating` modules.
 *
 * The single production implementation, `CatalogsBrandProductSearchIndexRefresher`, owns all indexing logic.
 * Callers that need the written document use `BrandProductSyncSearchIndexRefresher` in `catalogs-products`, a seam
 * this module cannot express because it cannot reference the upper-module `IndexedProduct`.
 */
interface BrandProductSearchIndexRefresher {
    /**
     * Synchronously refreshes the brand product search index for [productToken] on the calling (request) thread,
     * when [source] is sync-enabled (see `ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES`).
     *
     * "Sync" means the Elasticsearch document **write** is issued synchronously via [IndexRefreshMode.SYNC], which
     * flushes the write (`forceFlush = true`). It deliberately does **not** force an Elasticsearch `_refresh`, so
     * the write is not made immediately searchable on this thread; visibility instead follows the products index's
     * `refresh_interval` (~1s). The forced `_refresh` was dropped because under load it blocked the request thread
     * until the ES socket timeout (~30s) and shed traffic as 529s.
     *
     * Must be called outside a transaction; never throws (a write failure is logged and swallowed). This is the
     * fire-and-forget entrypoint for callers that only need the index refreshed, such as partial-scope inventory
     * refreshes.
     */
    fun maybeRefreshIndexSynchronously(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
        vararg updateScopes: IndexUpdateRequest.UpdateScope,
    )

    fun refreshIndexes(
        requests: List<IndexUpdateRequest>,
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        mode: IndexRefreshMode,
        aliasOverrides: List<String> = listOf(),
        useReplica: Boolean = false,
    )
}
