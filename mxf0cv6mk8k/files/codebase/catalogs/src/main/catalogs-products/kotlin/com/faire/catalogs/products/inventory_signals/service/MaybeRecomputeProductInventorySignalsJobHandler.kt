package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS
import com.faire.catalogs.products.sync.jobs.RecomputeProductInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.DebouncerJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

/**
 * Dedups [RecomputeProductInventorySignalsJob] publishes per-product across SQS messages via
 * the framework's [DebouncerJobHandler] (Redis SETNX, TTL = debounce period).
 *
 * For each product token in the incoming [MaybeRecomputeProductInventorySignalsJob.productTokens]:
 *   - No recent run: publish [RecomputeProductInventorySignalsJob] immediately (IMMEDIATE).
 *   - Recent run, no future fire: publish with delay = debounce period (SCHEDULED).
 *   - Recent run AND future fire scheduled: drop (DROPPED — the in-flight job will observe the commit).
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class MaybeRecomputeProductInventorySignalsJobHandler @Inject constructor() :
    DebouncerJobHandler<
        MaybeRecomputeProductInventorySignalsJob,
        RecomputeProductInventorySignalsJob,
        Token<PRODUCT>,
        >() {

    @Inject private lateinit var settings: Settings

    override fun getDebouncePeriod(): Duration =
        Duration.standardSeconds(settings.get(INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS).toLong())

    override fun getKeys(job: MaybeRecomputeProductInventorySignalsJob): Set<Token<PRODUCT>> =
        job.productTokens

    override fun createDebouncedJobs(
        keys: Set<Token<PRODUCT>>,
        initialJob: MaybeRecomputeProductInventorySignalsJob,
    ): List<RecomputeProductInventorySignalsJob> =
        keys.map { RecomputeProductInventorySignalsJob(productToken = it) }
}
