package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.products.search.indexer.BrandProductSearchIndexRefresher
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.product.ProductCreationSource

/**
 * Synchronous brand product search index refresh that reports what it wrote.
 *
 * Lives above [BrandProductSearchIndexRefresher] (in `catalogs-products`) because it returns [IndexedProduct],
 * which the lower `catalogs-product-search` module — where the abstract refresher lives to break a module
 * cycle — cannot reference. `ProductWriteService` depends on this so create/update/delete can observe the exact
 * index write the calculator pipeline made (for shadow comparison, and later direct indexing) without re-reading
 * it.
 */
internal interface BrandProductSyncSearchIndexRefresher {
    /**
     * Synchronously refreshes the brand product search index for [productToken] at FULL scope on the calling
     * thread, when [source] is sync-enabled, and reports the outcome as a [SyncIndexRefreshResult]. Must be called
     * outside a transaction; never throws.
     *
     * Only a FULL-scope refresh yields a full document, so this entrypoint is FULL-scoped by construction.
     * Partial-scope refreshes (which never produce a full document) go through
     * [BrandProductSearchIndexRefresher.maybeRefreshIndexSynchronously].
     */
    fun maybeRefreshIndexSynchronouslyReturningResult(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        source: ProductCreationSource,
    ): SyncIndexRefreshResult
}

/**
 * What a synchronous FULL-scope refresh wrote to the index for one product.
 */
internal sealed interface SyncIndexRefreshResult {
    /** The product was searchable and [document] was written. */
    data class Indexed(val document: IndexedProduct) : SyncIndexRefreshResult

    /** The product was not searchable, so its document was deleted from the index. */
    data object Deleted : SyncIndexRefreshResult

    /**
     * Nothing was written or deleted: the source is not sync-enabled, or the refresh failed (and was routed to the
     * async fallback).
     */
    data object NotRefreshed : SyncIndexRefreshResult
}
