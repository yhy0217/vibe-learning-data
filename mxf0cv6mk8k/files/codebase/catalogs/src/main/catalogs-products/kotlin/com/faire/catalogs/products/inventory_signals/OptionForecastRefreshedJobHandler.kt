package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.products.inventory_signals.metrics.OptionForecastRefreshedParseMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionForecastRefreshedParseMetric.Outcome
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionInventorySignalRecomputeRequestMetric.Source
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeOptionInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.OptionForecastRefreshedJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toTokenOrNull
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Consumes [OptionForecastRefreshedJob] notices from data science and publishes one
 * [MaybeRecomputeOptionInventorySignalsJob] so the existing per-option
 * [com.faire.core.jobqueue.DebouncerJobHandler] coalesces forecast refreshes with inventory edits.
 *
 * Does no database work: the forecast is already in DynamoDB when the message arrives.
 *
 * Every exit is [JobRun.done]. A body that fails to parse fails the same way on every redelivery, so
 * retrying it only delays the dead-letter, and a killswitch that makes the queue back up is not a
 * killswitch. What keeps that from hiding a broken contract is
 * [OptionForecastRefreshedParseMetric], which every message is counted against.
 *
 * Parsing runs before the [INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817] check on purpose, so the
 * parse metric still counts every message while the killswitch is off. The killswitch gates the
 * only thing with an effect, the publish.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class OptionForecastRefreshedJobHandler @Inject constructor(
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
) : JobHandler<OptionForecastRefreshedJob> {
    override fun handle(job: OptionForecastRefreshedJob): JobRun {
        val optionTokens = parseOptionTokens(job)
        if (optionTokens.isEmpty() || !settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817)) {
            return JobRun.done()
        }

        jobPublisher.publish(MaybeRecomputeOptionInventorySignalsJob(productOptionTokens = optionTokens))
        OptionInventorySignalRecomputeRequestMetric.record(Source.FORECAST_REFRESH, optionTokens.size)
        return JobRun.done()
    }

    private fun parseOptionTokens(job: OptionForecastRefreshedJob): Set<Token<PRODUCT_OPTION>> {
        val rawTokens = job.productOptionTokens
        if (rawTokens.isNullOrEmpty()) {
            OptionForecastRefreshedParseMetric.record(
                if (rawTokens == null) Outcome.MISSING_TOKEN_LIST else Outcome.EMPTY_BATCH,
            )
            return setOf()
        }

        // Kept as a list so a dropped token is not confused with one the DAG repeated in the batch.
        val parsedTokens = rawTokens.mapNotNull { it?.toTokenOrNull<PRODUCT_OPTION>() }
        OptionForecastRefreshedParseMetric.record(
            when {
                parsedTokens.size == rawTokens.size -> Outcome.PARSED
                parsedTokens.isEmpty() -> Outcome.UNPARSEABLE
                else -> Outcome.PARTIALLY_PARSED
            },
        )
        return parsedTokens.toSet()
    }
}
