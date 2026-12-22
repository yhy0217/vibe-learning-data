package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.WriteSession
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Schedules the asynchronous search-index refresh for a product write reported by the Hibernate search-index
 * listener ([com.faire.catalogs.products.search.listeners.service.CatalogBrandProductSearchIndexEventListener]) as
 * post-transaction work on the `brand-product-search-index` queue.
 *
 * The policy first drops the scopes a synchronous source refreshes in-request for the same write. If anything is
 * left, the product gets one FULL refresh recorded in the write's own session just before it commits, however many of
 * its rows change. If a synchronous refresh later throws, the refresher records the fallback refresh.
 *
 * Batching to one record per product per transaction saves inserts inside the user's transaction: the listener
 * reports every changed row, so without batching a write that touches a product and its options would insert one
 * record per changed row. Indexing would still be correct, since the queue coalesces a product's pending records when
 * it claims them; batching also keeps the event time at the first change. Separate transactions on the same product
 * still record separately.
 *
 * The listener passes [BrandProductSearchIndexWorkOrigin.PRODUCT_CREATE] for a product insert; every other write is a
 * [BrandProductSearchIndexWorkOrigin.PRODUCT_UPDATE].
 *
 * The work publisher is injected as a provider because it depends on the session factory that builds the listener.
 */
@Singleton
internal class BrandProductSearchIndexRefreshScheduler @Inject constructor(
    private val searchIndexSyncPolicy: SearchIndexSyncPolicy,
    private val workPublisherProvider: Provider<BrandProductSearchIndexWorkPublisher>,
) {
    fun schedule(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        changedScopes: Set<UpdateScope>,
        origin: BrandProductSearchIndexWorkOrigin,
    ) {
        if (searchIndexSyncPolicy.asyncListenerScopes(changedScopes).isEmpty()) return
        workPublisherProvider.get().publishFullRefreshBeforeCommit(session, productToken, origin)
    }
}
