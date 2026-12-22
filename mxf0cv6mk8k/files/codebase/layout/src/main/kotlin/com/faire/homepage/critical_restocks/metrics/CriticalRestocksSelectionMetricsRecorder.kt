package com.faire.homepage.critical_restocks.metrics

import com.faire.api.RuntimeTimeoutException
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.homepage.critical_restocks.CriticalRestocksRequest
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksAdmittedMetric.Labels.ARM
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksOutcomeMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksOutcomeMetric.Outcome
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectDurationMetric.Labels.EXIT_STAGE
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectTimeoutMetric.Labels.STAGE
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE))

@Singleton
internal class CriticalRestocksSelectionMetricsRecorder @Inject constructor(
    private val clock: Clock,
) {
    fun recordSuppressed(request: CriticalRestocksRequest, reason: SuppressReason, exitStage: CriticalRestocksStage) {
        val outcome = when (reason) {
            SuppressReason.DISABLED -> Outcome.DISABLED
            SuppressReason.NO_SCORES -> Outcome.NO_SCORES
            SuppressReason.SCORE_STALE -> Outcome.SCORE_STALE
            SuppressReason.SCORE_UNAVAILABLE -> Outcome.SCORE_UNAVAILABLE
            SuppressReason.BELOW_GATE -> Outcome.BELOW_GATE
            SuppressReason.BELOW_MIN_BRANDS -> Outcome.BELOW_MIN_BRANDS
            SuppressReason.POS_LINKED -> Outcome.POS_LINKED
            SuppressReason.ERROR -> Outcome.ERROR
        }
        recordOutcome(request, outcome, exitStage)
    }

    fun recordSelected(request: CriticalRestocksRequest, arm: Arm) {
        recordOutcome(request, Outcome.ADMITTED, CriticalRestocksStage.COMPLETE)
        CriticalRestocksAdmittedMetric.increment(ARM withValue arm)
    }

    fun recordRanking(outcome: CriticalRestocksRankingOutcomeMetric.Outcome) {
        CriticalRestocksRankingOutcomeMetric.increment(CriticalRestocksRankingOutcomeMetric.Labels.OUTCOME withValue outcome)
    }

    fun recordFailure(request: CriticalRestocksRequest, stage: CriticalRestocksStage, failure: Throwable) {
        if (failure is RuntimeTimeoutException) {
            CriticalRestocksSelectTimeoutMetric.increment(STAGE withValue stage)
        }
        val stageName = stage.name.lowercase()
        slowLogger.warn(
            key = "critical-restocks-${stageName.replace('_', '-')}-read-failed",
            throwable = failure,
            messageSupplier = { "Critical Restocks $stageName read failed" },
            metadataSupplier = {
                mapOf(LogMetadataKeys.RETAILER_TOKEN to request.retailerToken.id) +
                    CustomLogDetails.metadata("stage" to stageName)
            },
        )
    }

    private fun recordOutcome(request: CriticalRestocksRequest, outcome: Outcome, exitStage: CriticalRestocksStage) {
        CriticalRestocksOutcomeMetric.increment(OUTCOME withValue outcome)
        CriticalRestocksSelectDurationMetric.record(
            TimeUnit.NANOSECONDS.toMillis(clock.nanoTime() - request.startedAtNanos),
            EXIT_STAGE withValue exitStage,
        )
    }
}
