package com.faire.catalogs.pricing_parity.downrank.service

import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankBadRunGuardTrippedMetric
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankRowsWrittenMetric
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSignalActiveProductsMetric
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSyncDurationMetric
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSyncMetricMode
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSyncMetricOutcome
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSyncRunMetric
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_SHADOW_PINNED_UTC_HOUR
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_SYNC_MODE
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.catalogs.pricing_parity.downrank.PricingDownrankSyncMode
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.UUID

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

internal sealed interface PricingDownrankDailySyncOutcome {
    data object SkippedOff : PricingDownrankDailySyncOutcome

    data class Shadowed(
        val shadowRun: PricingDownrankShadowRun,
        val guardEvaluation: PricingDownrankBadRunGuardEvaluation,
    ) : PricingDownrankDailySyncOutcome

    data class GuardTripped(
        val plan: PricingDownrankSyncPlan,
        val evaluation: PricingDownrankBadRunGuardEvaluation.Tripped,
    ) : PricingDownrankDailySyncOutcome

    data class Written(
        val result: PricingDownrankSyncResult,
    ) : PricingDownrankDailySyncOutcome
}

/**
 * Coordinates the daily catalogs pricing downrank sync across `OFF`, `SHADOW`, and `WRITE` modes.
 *
 * `OFF` performs no reads or writes. `SHADOW` evaluates current read-replica rows with deadline
 * checks pinned to the scheduled daily DAG UTC cutoff hour, emits complete bounded batches and a
 * SHA-256 summary log for offline Snowflake comparison against `pricing_downrank_products_snapshot`,
 * and performs zero writes. Because SHADOW writes no state, its guard has no Catalogs baseline and only
 * exercises the first-run cap. `WRITE` computes the plan on a read replica, enforces
 * [PricingDownrankBadRunGuard], and applies writes outside any DB transaction via
 * [PricingDownrankSyncService.applyPlan]. A tripped guard only refreshes scores from primary state.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class PricingDownrankSyncCoordinator internal constructor(
    private val transactor: Transactor,
    private val syncService: PricingDownrankSyncService,
    private val signalSources: Set<PricingDownrankSignalSource>,
    private val scoreWriter: PricingDownrankScoreWriter,
    private val settings: Settings,
    private val clock: Clock,
    private val shadowMaxBatchSize: Int,
) {
    @Inject
    constructor(
        transactor: Transactor,
        syncService: PricingDownrankSyncService,
        signalSources: Set<PricingDownrankSignalSource>,
        scoreWriter: PricingDownrankScoreWriter,
        settings: Settings,
        clock: Clock,
    ) : this(
        transactor = transactor,
        syncService = syncService,
        signalSources = signalSources,
        scoreWriter = scoreWriter,
        settings = settings,
        clock = clock,
        shadowMaxBatchSize = PricingDownrankShadowRunBuilder.DEFAULT_MAX_BATCH_SIZE,
    )

    fun runDailySync(): PricingDownrankDailySyncOutcome {
        val startedAtMillis = clock.currentTimeMillis()
        val syncMode = settings.get(PRICING_DOWNRANK_SYNC_MODE)

        return when (syncMode) {
            PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_OFF,
            PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_UNKNOWN,
            -> {
                recordRunMetrics(
                    mode = PricingDownrankSyncMetricMode.OFF,
                    outcome = PricingDownrankSyncMetricOutcome.SKIPPED_OFF,
                    startedAtMillis = startedAtMillis,
                )
                PricingDownrankDailySyncOutcome.SkippedOff
            }

            PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_SHADOW -> {
                runShadow(startedAtMillis = startedAtMillis)
            }

            PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_WRITE -> {
                runWrite(startedAtMillis = startedAtMillis)
            }
        }
    }

    private fun runShadow(startedAtMillis: Long): PricingDownrankDailySyncOutcome.Shadowed {
        val replicaEvaluationTime = clock.currentDateTime()
        val runId = UUID.randomUUID().toString()
        val scheduledUtcHour = settings.get(PRICING_DOWNRANK_SHADOW_PINNED_UTC_HOUR).toInt()
        val scheduledDagCutoffTime = PricingDownrankShadowRunBuilder.scheduledDagCutoffTime(
            replicaEvaluationTime = replicaEvaluationTime,
            scheduledUtcHour = scheduledUtcHour,
        )
        val targetSnapshotDate = scheduledDagCutoffTime.toLocalDate()

        val (scheduledCutoffPlan, liveReplicaPlan) = try {
            transactor.callReplicaReadOnly { session ->
                val cutoffPlan = syncService.computePlan(
                    session = session,
                    sources = signalSources,
                    now = scheduledDagCutoffTime,
                )
                val livePlan = syncService.computePlan(
                    session = session,
                    sources = signalSources,
                    now = replicaEvaluationTime,
                )
                cutoffPlan to livePlan
            }
        } catch (e: Exception) {
            recordRunMetrics(
                mode = PricingDownrankSyncMetricMode.SHADOW,
                outcome = PricingDownrankSyncMetricOutcome.FAILED,
                startedAtMillis = startedAtMillis,
            )
            logger.error(
                throwable = e,
                message = "pricing_downrank_shadow_failed",
                metadata = CustomLogDetails.metadata(
                    "runId" to runId,
                    "targetSnapshotDate" to targetSnapshotDate.toString(),
                ),
            )
            throw e
        }

        recordActiveSignalMetrics(mode = PricingDownrankSyncMetricMode.SHADOW, plan = scheduledCutoffPlan)

        val shadowRun = PricingDownrankShadowRunBuilder.build(
            runId = runId,
            scheduledCutoffPlan = scheduledCutoffPlan,
            liveReplicaPlan = liveReplicaPlan,
            maxBatchSize = shadowMaxBatchSize,
        )
        emitShadowRunLogs(shadowRun)

        val guardConfig = loadGuardConfig()
        val guardEvaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = scheduledCutoffPlan.previousActiveProductCount,
            nextActiveCount = scheduledCutoffPlan.activeScoresByProductToken.size,
            addedCount = scheduledCutoffPlan.addedProductTokens.size,
            removedCount = scheduledCutoffPlan.liftedProductTokens.size,
            config = guardConfig,
        )
        if (guardEvaluation is PricingDownrankBadRunGuardEvaluation.Tripped) {
            PricingDownrankBadRunGuardTrippedMetric.increment(
                PricingDownrankBadRunGuardTrippedMetric.Labels.MODE withValue PricingDownrankSyncMetricMode.SHADOW,
                PricingDownrankBadRunGuardTrippedMetric.Labels.REASON withValue guardEvaluation.reason,
            )
            logger.warn(
                "pricing_downrank_bad_run_guard_would_trip_in_shadow",
                CustomLogDetails.metadata(
                    "runId" to runId,
                    "targetSnapshotDate" to targetSnapshotDate.toString(),
                    "reason" to guardEvaluation.reason.name,
                    "previousActiveCount" to guardEvaluation.previousActiveCount,
                    "nextActiveCount" to guardEvaluation.nextActiveCount,
                    "addedCount" to guardEvaluation.addedCount,
                    "removedCount" to guardEvaluation.removedCount,
                    "changedCount" to guardEvaluation.changedCount,
                ),
            )
        }

        recordRunMetrics(
            mode = PricingDownrankSyncMetricMode.SHADOW,
            outcome = PricingDownrankSyncMetricOutcome.SUCCESS,
            startedAtMillis = startedAtMillis,
        )

        return PricingDownrankDailySyncOutcome.Shadowed(
            shadowRun = shadowRun,
            guardEvaluation = guardEvaluation,
        )
    }

    private fun runWrite(startedAtMillis: Long): PricingDownrankDailySyncOutcome {
        val runNow = clock.currentDateTime()
        val plan = try {
            transactor.callReplicaReadOnly { session ->
                syncService.computePlan(
                    session = session,
                    sources = signalSources,
                    now = runNow,
                )
            }
        } catch (e: Exception) {
            recordRunMetrics(
                mode = PricingDownrankSyncMetricMode.WRITE,
                outcome = PricingDownrankSyncMetricOutcome.FAILED,
                startedAtMillis = startedAtMillis,
            )
            logger.error(
                throwable = e,
                message = "pricing_downrank_sync_plan_failed",
            )
            throw e
        }

        recordActiveSignalMetrics(mode = PricingDownrankSyncMetricMode.WRITE, plan = plan)

        val guardConfig = loadGuardConfig()
        val guardEvaluation = PricingDownrankBadRunGuard.evaluate(
            previousActiveCount = plan.previousActiveProductCount,
            nextActiveCount = plan.activeScoresByProductToken.size,
            addedCount = plan.addedProductTokens.size,
            removedCount = plan.liftedProductTokens.size,
            config = guardConfig,
        )
        val guardTrip = guardEvaluation as? PricingDownrankBadRunGuardEvaluation.Tripped
        if (guardTrip != null) {
            PricingDownrankBadRunGuardTrippedMetric.increment(
                PricingDownrankBadRunGuardTrippedMetric.Labels.MODE withValue PricingDownrankSyncMetricMode.WRITE,
                PricingDownrankBadRunGuardTrippedMetric.Labels.REASON withValue guardTrip.reason,
            )
            logger.error(
                message = "pricing_downrank_bad_run_guard_tripped",
                metadata = CustomLogDetails.metadata(
                    "reason" to guardTrip.reason.name,
                    "previousActiveCount" to guardTrip.previousActiveCount,
                    "nextActiveCount" to guardTrip.nextActiveCount,
                    "addedCount" to guardTrip.addedCount,
                    "removedCount" to guardTrip.removedCount,
                    "changedCount" to guardTrip.changedCount,
                    "changePercent" to (guardTrip.changePercent?.toString() ?: "N/A"),
                    "maxChangedProducts" to guardConfig.maxChangedProducts,
                    "maxChangePercent" to guardConfig.maxChangePercent,
                    "maxInitialActiveProducts" to guardConfig.maxInitialActiveProducts,
                ),
            )
        }

        return try {
            val result = if (guardTrip == null) {
                syncService.applyPlan(plan = plan, writer = scoreWriter)
            } else {
                syncService.refreshCurrentScores(plan = plan, writer = scoreWriter)
            }
            recordRowsWrittenMetrics(
                activeCount = result.writtenActiveScoresByProductToken.size,
                liftedCount = result.writtenLiftedProductTokens.size,
                failedCount = 0,
            )
            recordRunMetrics(
                mode = PricingDownrankSyncMetricMode.WRITE,
                outcome = if (guardTrip == null) {
                    PricingDownrankSyncMetricOutcome.SUCCESS
                } else {
                    PricingDownrankSyncMetricOutcome.GUARD_TRIPPED
                },
                startedAtMillis = startedAtMillis,
            )
            logger.info(
                if (guardTrip == null) "pricing_downrank_sync_completed" else "pricing_downrank_guard_refresh_completed",
                CustomLogDetails.metadata(
                    "previousActiveCount" to plan.previousActiveProductCount,
                    "activeWrittenCount" to result.writtenActiveScoresByProductToken.size,
                    "liftedWrittenCount" to result.writtenLiftedProductTokens.size,
                    "deletedSignalRowCount" to result.deletedSignalRowCount,
                ),
            )
            if (guardTrip == null) {
                PricingDownrankDailySyncOutcome.Written(result)
            } else {
                PricingDownrankDailySyncOutcome.GuardTripped(plan, guardTrip)
            }
        } catch (e: PricingDownrankSyncPartialFailureException) {
            val failedCount = e.failedProductTokens.size
            val succeededActiveCount = e.result.writtenActiveScoresByProductToken.size
            val succeededLiftedCount = e.result.writtenLiftedProductTokens.size
            recordRowsWrittenMetrics(
                activeCount = succeededActiveCount,
                liftedCount = succeededLiftedCount,
                failedCount = failedCount,
            )
            recordRunMetrics(
                mode = PricingDownrankSyncMetricMode.WRITE,
                outcome = PricingDownrankSyncMetricOutcome.PARTIAL_FAILURE,
                startedAtMillis = startedAtMillis,
            )
            logger.error(
                throwable = e,
                message = "pricing_downrank_sync_partial_failure",
                metadata = CustomLogDetails.metadata(
                    "succeededActiveCount" to succeededActiveCount,
                    "succeededLiftedCount" to succeededLiftedCount,
                    "failedCount" to failedCount,
                    "deletedSignalRowCount" to e.result.deletedSignalRowCount,
                ),
            )
            throw e
        } catch (e: Exception) {
            recordRunMetrics(
                mode = PricingDownrankSyncMetricMode.WRITE,
                outcome = PricingDownrankSyncMetricOutcome.FAILED,
                startedAtMillis = startedAtMillis,
            )
            logger.error(
                throwable = e,
                message = "pricing_downrank_sync_failed",
            )
            throw e
        }
    }

    private fun loadGuardConfig(): PricingDownrankBadRunGuardConfig = PricingDownrankBadRunGuardConfig(
        maxChangedProducts = settings.get(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS),
        maxChangePercent = settings.get(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT),
        minBaselineForPercentGuard = settings.get(PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD),
        maxInitialActiveProducts = settings.get(PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS),
    )

    private fun emitShadowRunLogs(shadowRun: PricingDownrankShadowRun) {
        for (batch in shadowRun.batches) {
            logger.info(
                PricingDownrankShadowRunBuilder.BATCH_LOG_MESSAGE,
                batch.toLogMetadata(shadowRun),
            )
        }
        logger.info(
            PricingDownrankShadowRunBuilder.SUMMARY_LOG_MESSAGE,
            shadowRun.toSummaryLogMetadata(),
        )
    }

    private fun recordActiveSignalMetrics(
        mode: PricingDownrankSyncMetricMode,
        plan: PricingDownrankSyncPlan,
    ) {
        for ((signal, activeCount) in plan.activeProductCountBySignal) {
            PricingDownrankSignalActiveProductsMetric.record(
                activeCount,
                PricingDownrankSignalActiveProductsMetric.Labels.MODE withValue mode,
                PricingDownrankSignalActiveProductsMetric.Labels.SIGNAL withValue signal.id,
            )
        }
        PricingDownrankSignalActiveProductsMetric.record(
            plan.activeScoresByProductToken.size,
            PricingDownrankSignalActiveProductsMetric.Labels.MODE withValue mode,
            PricingDownrankSignalActiveProductsMetric.Labels.SIGNAL withValue
                PricingDownrankSignalActiveProductsMetric.COMBINED_SIGNAL_LABEL,
        )
    }

    private fun recordRowsWrittenMetrics(
        activeCount: Int,
        liftedCount: Int,
        failedCount: Int,
    ) {
        PricingDownrankRowsWrittenMetric.record(
            activeCount,
            PricingDownrankRowsWrittenMetric.Labels.WRITE_TYPE withValue
                PricingDownrankRowsWrittenMetric.WriteType.ACTIVE,
        )
        PricingDownrankRowsWrittenMetric.record(
            liftedCount,
            PricingDownrankRowsWrittenMetric.Labels.WRITE_TYPE withValue
                PricingDownrankRowsWrittenMetric.WriteType.LIFTED,
        )
        PricingDownrankRowsWrittenMetric.record(
            failedCount,
            PricingDownrankRowsWrittenMetric.Labels.WRITE_TYPE withValue
                PricingDownrankRowsWrittenMetric.WriteType.FAILED,
        )
    }

    private fun recordRunMetrics(
        mode: PricingDownrankSyncMetricMode,
        outcome: PricingDownrankSyncMetricOutcome,
        startedAtMillis: Long,
    ) {
        val durationMillis = (clock.currentTimeMillis() - startedAtMillis).coerceAtLeast(0L)
        PricingDownrankSyncRunMetric.increment(
            PricingDownrankSyncRunMetric.Labels.MODE withValue mode,
            PricingDownrankSyncRunMetric.Labels.OUTCOME withValue outcome,
        )
        PricingDownrankSyncDurationMetric.record(
            durationMillis,
            PricingDownrankSyncDurationMetric.Labels.MODE withValue mode,
            PricingDownrankSyncDurationMetric.Labels.OUTCOME withValue outcome,
        )
    }
}
