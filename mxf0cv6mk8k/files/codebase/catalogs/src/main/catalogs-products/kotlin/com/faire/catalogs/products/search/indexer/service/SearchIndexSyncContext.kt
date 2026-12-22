package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val deferredScopesOnThread: ThreadLocal<Set<UpdateScope>> = ThreadLocal.withInitial { setOf() }

/**
 * Transaction-scoped record of the search-index [UpdateScope]s that the current write is refreshing
 * synchronously, or leaving for the nightly products index rebuild.
 *
 * The synchronous refresh path declares the scopes it will handle via [withSynchronousScopes];
 * [BrandProductSearchIndexRefreshScheduler], which handles the Hibernate listener's async refreshes, reads
 * them and schedules no async refresh for those scopes, so a single write's index update takes exactly one
 * route. Declaring the scopes rather than inferring them from the change source keeps this precise: the same
 * source can drive either a full product refresh or a partial inventory refresh, and only the declared scopes
 * are suppressed.
 *
 * A bulk writer whose rows the nightly rebuild reads anyway declares scopes via [withDeferredScopes] instead.
 * The scheduler skips those too, and nothing refreshes them until the rebuild. They are kept apart from the
 * synchronous scopes because the synchronous refresher's fallback reads only those.
 *
 * State is held per thread and restored on block exit, matching the request thread that runs both the write
 * and its Hibernate flush.
 */
@Singleton
internal class SearchIndexSyncContext @Inject constructor() {
    private val synchronousScopes = ThreadLocal.withInitial { setOf<UpdateScope>() }

    fun synchronouslyHandledScopes(): Set<UpdateScope> = synchronousScopes.get()

    fun deferredScopes(): Set<UpdateScope> = deferredScopesOnThread.get()

    fun <T> withSynchronousScopes(scopes: Set<UpdateScope>, block: () -> T): T =
        withScopes(synchronousScopes, scopes, block)

    fun <T> withDeferredScopes(scopes: Set<UpdateScope>, block: () -> T): T =
        withScopes(deferredScopesOnThread, scopes, block)

    private fun <T> withScopes(declared: ThreadLocal<Set<UpdateScope>>, scopes: Set<UpdateScope>, block: () -> T): T {
        val previous = declared.get()
        return try {
            declared.set(previous + scopes)
            block()
        } finally {
            declared.set(previous)
        }
    }
}
