package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductCreationSource
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Single source of truth for how a product write's search-index refresh is routed.
 *
 * A source is indexed synchronously when its [ProductCreationSource.createdWith] is listed in
 * [ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES] ([indexesSynchronously]). Both the synchronous refresher
 * and the write paths that stand the async listener down consult it so the two sides cannot drift.
 *
 * It also owns the async listener's residual-scope decision ([asyncListenerScopes]), reading [SearchIndexSyncContext]
 * so call sites do not reimplement the routing rules.
 *
 * See this package's README.md for the end-to-end routing model: the two routes, the one-route (no double-index)
 * invariant, and the synchronous-refresh fallback.
 */
@Singleton
internal class SearchIndexSyncPolicy @Inject constructor(
    private val settings: Settings,
    private val searchIndexSyncContext: SearchIndexSyncContext,
) {
    /**
     * Whether [source]'s write is indexed synchronously in-request (a full refresh right after commit) rather
     * than asynchronously. True when the source's [ProductCreationSource.createdWith] is listed in
     * [ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES]; a null source (e.g. a delete with no recorded source)
     * is asynchronous. Every route consults this single decision: for a synchronous source the in-request
     * refresh runs and the async listener stands down, so the write takes one route.
     */
    fun indexesSynchronously(source: ProductCreationSource?): Boolean =
        source != null &&
            settings.get(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES).contains(source.createdWith)

    /**
     * The scopes the async listener must still schedule after dropping the ones a synchronous source refreshes
     * in-request for the current write (they get a full post-commit refresh) and the ones a bulk writer left for
     * the nightly products index rebuild. When neither was declared, the changed scopes are returned unchanged.
     */
    fun asyncListenerScopes(changedScopes: Set<UpdateScope>): Set<UpdateScope> =
        changedScopes - searchIndexSyncContext.synchronouslyHandledScopes() - searchIndexSyncContext.deferredScopes()
}
