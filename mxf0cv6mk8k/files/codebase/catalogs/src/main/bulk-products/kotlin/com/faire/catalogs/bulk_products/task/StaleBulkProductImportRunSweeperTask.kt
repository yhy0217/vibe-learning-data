package com.faire.catalogs.bulk_products.task

import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries.StaleRunCandidate
import com.faire.catalogs.bulk_products.service.StaleBulkProductImportRunCloser
import com.faire.catalogs.bulk_products.service.StaleRunCloseOutcome
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_STALE_RUN_SWEEPER_261207
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Duration

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)
private val STALE_AFTER = Duration.standardHours(24)
private val LOOKBACK = Duration.standardDays(14)
private const val MAX_RUNS_PER_SWEEP = 50
private const val CANDIDATE_PAGE_SIZE = 50

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class StaleBulkProductImportRunSweeperTask @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val closer: StaleBulkProductImportRunCloser,
) : Task {
    private val slowLogger = SlowLogger(logger)

    override fun doWork() {
        if (!settings.get(ENABLE_STALE_RUN_SWEEPER_261207)) return

        val now = clock.currentDateTime()
        val staleBefore = now.minus(STALE_AFTER)
        val updatedAfter = now.minus(LOOKBACK)
        var after: StaleRunCandidate? = null
        var closedCount = 0

        while (true) {
            val candidates = transactor.callReplicaReadOnly { session ->
                CatalogsBulkProductImportRunQueries.findStaleRunCandidatePage(
                    session = session,
                    updatedAfter = updatedAfter,
                    updatedBefore = staleBefore,
                    limit = CANDIDATE_PAGE_SIZE,
                    after = after,
                )
            }
            after = candidates.lastOrNull() ?: return
            for (candidate in candidates) {
                if (tryClose(candidate, staleBefore)) {
                    closedCount++
                    if (closedCount == MAX_RUNS_PER_SWEEP) return
                }
            }
            if (candidates.size < CANDIDATE_PAGE_SIZE) return
        }
    }

    private fun tryClose(candidate: StaleRunCandidate, staleBefore: DateTime): Boolean {
        val outcome = try {
            closer.close(candidate.id, staleBefore)
        } catch (e: Exception) {
            slowLogger.error(
                key = "stale-run-close-failed",
                throwable = e,
                messageSupplier = { "Failed to close stale bulk product import run" },
                metadataSupplier = { CustomLogDetails.metadata("runToken" to candidate.token.id) },
            )
            StaleRunSweeperMetric.increment(StaleRunSweeperMetric.Labels.OUTCOME withValue "ERROR")
            return false
        }
        StaleRunSweeperMetric.increment(StaleRunSweeperMetric.Labels.OUTCOME withValue outcome.name)
        if (outcome != StaleRunCloseOutcome.SKIPPED) {
            logger.info(
                "Closed stale bulk product import run",
                CustomLogDetails.metadata("runToken" to candidate.token.id, "outcome" to outcome.name),
            )
            return true
        }
        return false
    }
}

private object StaleRunSweeperMetric : LongCounterMetric<StaleRunSweeperMetric>(
    MetricDefinition(
        name = "faire.bulk_product_import.stale_run_sweeper",
        description = "Counts stale bulk product import run sweep attempts by outcome.",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<StaleRunSweeperMetric>() {
        val OUTCOME = stringLabel(
            name = "outcome",
            description = "How the stale run sweep attempt ended.",
        )
    }
}
