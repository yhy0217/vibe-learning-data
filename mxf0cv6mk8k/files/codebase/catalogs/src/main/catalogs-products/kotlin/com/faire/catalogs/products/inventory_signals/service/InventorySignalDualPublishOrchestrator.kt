package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric.Source
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.WriteSession

/**
 * Pure orchestration step extracted from [InventoryInsightsSignalInputChangeHibernateEventListener].
 *
 * Given the per-transaction accumulator of touched option tokens, this object publishes one
 * [MaybeRecomputeOptionInventorySignalsJob] carrying the full option-token set for the drain,
 * resolves their parent product tokens via a single batched `session.getByTokens` SELECT, dedupes
 * them, and emits one [MaybeRecomputeProductInventorySignalsJob] carrying the full product-token set.
 * Both Maybe-job handlers funnel into the framework's [com.faire.core.jobqueue.DebouncerJobHandler],
 * which dedups per option / per product across SQS messages.
 */
internal object InventorySignalDualPublishOrchestrator {
    fun publishDualJobs(
        session: WriteSession,
        publisher: JobPublisher,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ) {
        if (optionTokens.isEmpty()) return

        publisher.publish(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = optionTokens))
        OptionInventorySignalRecomputeRequestMetric.record(Source.UNITS_SOLD_SYNC, optionTokens.size)

        // Bypass `ProductOptionQueries.findByTokens` to avoid its >100-token IN-clause WARN log on
        // every ~1000-row sync batch. `session.getByTokens` does identical internal chunking at
        // BATCH_FETCH_CHUNK_SIZE (500) but emits no warning. Returns only options that still exist —
        // options deleted/missing between the units-sold write and pre-commit are silently skipped
        // (the option job will short-circuit on its own). Dedupe product tokens after the lookup so
        // multiple options under the same product fan into one product token in the Maybe-job set.
        val productTokens = session.getByTokens(DbCatalogProductOption::class.java, optionTokens)
            .mapToSet { dbOption -> dbOption.productToken }
        if (productTokens.isNotEmpty()) {
            publisher.publish(MaybeRecomputeProductInventorySignalsJob(productTokens = productTokens))
        }
    }
}
