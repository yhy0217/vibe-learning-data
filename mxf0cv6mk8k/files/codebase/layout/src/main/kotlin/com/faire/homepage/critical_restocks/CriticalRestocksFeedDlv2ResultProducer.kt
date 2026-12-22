package com.faire.homepage.critical_restocks

import com.faire.api.RuntimeTimeoutException
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedScoresCacheMetric
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedScoresCacheMetric.Labels.OUTCOME
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksFeedScoresCacheMetric.Outcome
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE))

/**
 * The home feed's DLV2 result: the homepage's stored scores when found, due order otherwise. Never fails, so the
 * feed's selection doesn't record a ranking timeout or error; `ranking_outcome` belongs to the homepage request that
 * ranked.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksFeedDlv2ResultProducer @Inject constructor() : Producer {
    @Produces
    fun produces(cachedScores: Result<CriticalRestocksCachedDlv2Scores>): CriticalRestocksDlv2Result {
        val lookup = cachedScores.getOrElse { failure ->
            slowLogger.warn(
                key = "critical-restocks-dlv2-scores-cache-read-failed",
                throwable = failure,
                messageSupplier = { "Critical Restocks DLV2 scores cache read failed" },
            )
            return cacheMiss(if (failure is RuntimeTimeoutException) Outcome.TIMEOUT else Outcome.ERROR)
        }
        return when (lookup) {
            CriticalRestocksCachedDlv2Scores.NotLookedUp -> CriticalRestocksDlv2Result.CacheMiss
            CriticalRestocksCachedDlv2Scores.Missing -> cacheMiss(Outcome.MISS)
            is CriticalRestocksCachedDlv2Scores.Found -> {
                CriticalRestocksFeedScoresCacheMetric.increment(OUTCOME withValue Outcome.HIT)
                CriticalRestocksDlv2Result.Cached(lookup.scores)
            }
        }
    }

    private fun cacheMiss(outcome: Outcome): CriticalRestocksDlv2Result {
        CriticalRestocksFeedScoresCacheMetric.increment(OUTCOME withValue outcome)
        return CriticalRestocksDlv2Result.CacheMiss
    }
}
