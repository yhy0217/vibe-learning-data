package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS
import com.faire.catalogs.products.sync.jobs.RecomputeOptionInventorySignalsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.DebouncerJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

/**
 * Dedups [RecomputeOptionInventorySignalsJob] publishes per-option across SQS messages via
 * the framework's [DebouncerJobHandler] (Redis SETNX, TTL = debounce period).
 *
 * For each option token in the incoming [MaybeRecomputeOptionInventorySignalsJob.productOptionTokens]:
 *   - No recent run: publish [RecomputeOptionInventorySignalsJob] immediately (IMMEDIATE).
 *   - Recent run, no future fire: publish with delay = debounce period (SCHEDULED).
 *   - Recent run AND future fire scheduled: drop (DROPPED — the in-flight job will observe the commit).
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class MaybeRecomputeOptionInventorySignalsJobHandler @Inject constructor() :
    DebouncerJobHandler<
        MaybeRecomputeOptionInventorySignalsJob,
        RecomputeOptionInventorySignalsJob,
        Token<PRODUCT_OPTION>,
        >() {

    @Inject private lateinit var settings: Settings

    override fun getDebouncePeriod(): Duration =
        Duration.standardSeconds(settings.get(INVENTORY_SIGNAL_OPTION_RECOMPUTE_DELAY_SECONDS).toLong())

    override fun getKeys(job: MaybeRecomputeOptionInventorySignalsJob): Set<Token<PRODUCT_OPTION>> =
        job.productOptionTokens

    override fun createDebouncedJobs(
        keys: Set<Token<PRODUCT_OPTION>>,
        initialJob: MaybeRecomputeOptionInventorySignalsJob,
    ): List<RecomputeOptionInventorySignalsJob> =
        keys.map { RecomputeOptionInventorySignalsJob(productOptionToken = it) }
}
