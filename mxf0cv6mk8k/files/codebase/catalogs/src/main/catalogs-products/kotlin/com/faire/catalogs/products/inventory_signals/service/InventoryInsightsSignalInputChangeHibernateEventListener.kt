@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.products.inventory_signals.service.InventorySignalDualPublishOrchestrator
import com.faire.catalogs.products.inventory_signals.service.InventorySignalUpdateListener
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.havePropertiesChanged
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister
import kotlin.concurrent.getOrSet

// Per-thread accumulator: option tokens touched in the current transaction. Drained at pre-commit
// time so the productToken lookup runs once per transaction (batched), not once per POST_* event.
private val pendingOptionTokens: ThreadLocal<MutableSet<Token<PRODUCT_OPTION>>> = ThreadLocal()

/**
 * Publishes [RecomputeOptionInventorySignalsJob] and [RecomputeProductInventorySignalsJob] when units-sold
 * materialization changes for a product option. Sibling of [InventorySignalUpdateListener] (inventory
 * input source).
 *
 * The per-product publish needs `productToken`, which [DbCatalogProductOptionUnitsSold] does not carry.
 * Resolving it inline in POST_* would issue a primary-key SELECT per event — and the dominant writer
 * (`ProductOptionUnitsSoldSyncUpsertJobHandler`) never loads the parent `DbCatalogProductOption`, so the
 * lookup misses L1. To avoid ~N extra SELECTs per ~1000-row SQS sync batch, this listener:
 *
 *   1. Accumulates touched option tokens in a per-thread `Set` during POST_* dispatch.
 *   2. On the first entity of a transaction, registers a `session.addPostRollbackTask` (cleans up the
 *      ThreadLocal on rollback) and a `session.addPreCommitTask` (drains and publishes).
 *   3. At pre-commit time, drains the set, batches the option recompute jobs through
 *      [JobPublisher.publishInBatch], resolves product tokens via `session.getByTokens` (chunked
 *      `IN (...)` SELECTs at `BATCH_FETCH_CHUNK_SIZE=500`, no IN-clause warn), dedupes them, and
 *      publishes the product recompute jobs through [JobPublisher.publishBatch] with a per-job delay.
 *
 * Mirrors the canonical Faire pre-commit pattern used by
 * `com.faire.product.RecordSharedAttributesChangeEventListener`, with the additional batched lookup +
 * post-lookup product-token dedup specific to the option->product fan-in.
 *
 * Product-job publishes are delayed by [INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS] (default 60s)
 * so per-option signal writes commit before the product rollup handler reads them ("settle then rollup"
 * pattern). Option-job publishes remain immediate.
 *
 * Fires on POST_INSERT (new row), POST_UPDATE (when a tracked units-sold count actually changes), and
 * POST_DELETE (row cleaned up because units dropped to zero).
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryInsightsSignalInputChangeHibernateEventListener @Inject constructor(
    // Providers break a Guice cycle: this listener is registered with the Hibernate session factory at
    // Transactor construction time, but JobPublisher and Transactor transitively depend on Transactor.
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val transactorProvider: Provider<Transactor>,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostInsert(event: PostInsertEvent) {
        val dbUnitsSold = event.entity as? DbCatalogProductOptionUnitsSold ?: return
        maybeEnqueue(dbUnitsSold)
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbUnitsSold = event.entity as? DbCatalogProductOptionUnitsSold ?: return

        val tracked = setOf(
            DbCatalogProductOptionUnitsSold::unitsSold7d,
            DbCatalogProductOptionUnitsSold::unitsSold30d,
            DbCatalogProductOptionUnitsSold::unitsSold90d,
        )
        if (!event.havePropertiesChanged<DbCatalogProductOptionUnitsSold>(tracked)) return

        maybeEnqueue(dbUnitsSold)
    }

    override fun onPostDelete(event: PostDeleteEvent) {
        val dbUnitsSold = event.entity as? DbCatalogProductOptionUnitsSold ?: return
        maybeEnqueue(dbUnitsSold)
    }

    private fun maybeEnqueue(dbUnitsSold: DbCatalogProductOptionUnitsSold) {
        val pending = pendingOptionTokens.getOrSet { mutableSetOf() }
        val first = pending.isEmpty()
        pending += dbUnitsSold.productOptionToken
        if (!first) return

        // Wrap session acquisition + both registrations together: if anything between mutating
        // the ThreadLocal and successfully registering both hooks throws, the catch clears it.
        // Without this, a thread would be permanently poisoned — `pending` stays non-empty,
        // `first` is never true again, and no pre-commit/post-rollback tasks ever fire.
        try {
            // POST_* always runs inside an active session — fail loudly if that invariant breaks.
            val session = transactorProvider.get().joinReadWrite()
                ?: error("POST_* event must run inside an active session")
            // Register cleanup FIRST so a throw from addPreCommitTask still triggers ThreadLocal
            // cleanup on the inevitable rollback.
            session.addPostRollbackTask { pendingOptionTokens.remove() }
            session.addPreCommitTask { drainAndPublish() }
        } catch (e: Exception) {
            pendingOptionTokens.remove()
            throw e
        }
    }

    private fun drainAndPublish() {
        val tokens = pendingOptionTokens.get().orEmpty()
        pendingOptionTokens.remove()
        if (tokens.isEmpty()) return

        val session = transactorProvider.get().joinReadWrite()
            ?: error("pre-commit task must run inside an active session")

        InventorySignalDualPublishOrchestrator.publishDualJobs(
            session = session,
            publisher = jobPublisherProvider.get(),
            optionTokens = tokens,
        )
    }
}
