package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.post_transaction_work.PostTransactionWorkPublisher
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Records a brand product search-index refresh as post-transaction work inside the caller's write transaction.
 *
 * Every record is a single [UpdateScope.FULL] refresh keyed by product token, so the worker re-indexes the whole
 * product from current state. FULL is required, not just safe: the queue coalesces a product's pending records down
 * to the newest one, which is only correct when any record covers everything an older one would have.
 */
@Singleton
internal class BrandProductSearchIndexWorkPublisher @Inject constructor(
    private val publisher: PostTransactionWorkPublisher<BrandProductSearchIndexRefresh>,
    private val clock: Clock,
) {
    private val pendingRefreshes = ThreadLocal<PendingRefreshes>()

    fun publishFullRefresh(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        origin: BrandProductSearchIndexWorkOrigin,
    ) {
        publish(session, productToken, PendingRefresh(clock.currentTimeMillis(), origin))
    }

    /**
     * Queues a FULL refresh for [productToken] that is recorded once, just before [session] commits, however many
     * times the product is queued in that transaction, stamped with the time the product was first queued. Nothing is
     * recorded if the transaction rolls back.
     *
     * [publishFullRefresh] inserts a row on every call, so a caller that reports each changed row would otherwise
     * insert one row per row it reports. Indexing does not depend on this, because the queue coalesces a product's
     * pending records when it claims them. What it saves is the extra inserts inside the write transaction, and it
     * keeps the event time at the first change instead of the last one that coalescing would keep. It only merges
     * within one transaction.
     *
     * The recorded refresh keeps the first [origin], except that [BrandProductSearchIndexWorkOrigin.PRODUCT_CREATE]
     * wins whenever it is queued: the transaction that creates a product also inserts its options, which are reported
     * as updates, and the refresh should count as the create.
     */
    fun publishFullRefreshBeforeCommit(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        origin: BrandProductSearchIndexWorkOrigin,
    ) {
        val pending = pendingRefreshes.get()?.takeIf { it.session === session } ?: startPendingRefreshes(session)
        val queued = pending.refreshesByProduct[productToken]
        pending.refreshesByProduct[productToken] = when {
            queued == null -> PendingRefresh(clock.currentTimeMillis(), origin)
            origin == BrandProductSearchIndexWorkOrigin.PRODUCT_CREATE -> queued.copy(origin = origin)
            else -> queued
        }
    }

    private fun startPendingRefreshes(session: WriteSession): PendingRefreshes {
        val pending = PendingRefreshes(session)
        pendingRefreshes.set(pending)
        session.addBeforeTransactionCompleteTask { recordPendingRefreshes(pending) }
        session.addPostRollbackTask { clearIfCurrent(pending) }
        return pending
    }

    private fun recordPendingRefreshes(pending: PendingRefreshes) {
        // Cleared before recording so a product queued by a later flush in this transaction starts a new batch with
        // its own before-commit task instead of joining one that has already been recorded.
        clearIfCurrent(pending)
        for ((productToken, refresh) in pending.refreshesByProduct) {
            publish(pending.session, productToken, refresh)
        }
    }

    private fun clearIfCurrent(pending: PendingRefreshes) {
        if (pendingRefreshes.get() === pending) {
            pendingRefreshes.remove()
        }
    }

    private fun publish(session: WriteSession, productToken: Token<PRODUCT>, pending: PendingRefresh) {
        val refresh = IndexUpdateRequest
            .of(productToken, pending.eventTimestampMillis, UpdateScope.FULL)
            .toBrandProductSearchIndexRefresh()
        publisher.publishEntityWork(session, productToken.id, refresh, pending.origin)
    }

    private data class PendingRefresh(
        val eventTimestampMillis: Long,
        val origin: BrandProductSearchIndexWorkOrigin,
    )

    private class PendingRefreshes(val session: WriteSession) {
        val refreshesByProduct = linkedMapOf<Token<PRODUCT>, PendingRefresh>()
    }
}
