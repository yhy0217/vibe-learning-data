package com.faire.homepage.critical_restocks

import com.faire.api.RuntimeTimeoutException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Eligible
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Miss
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Selected
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SelectedProduct
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Suppressed
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksSelectionMetricsRecorder
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksStage
import com.faire.layout.CriticalRestocksThresholds
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.HomePageSetting.HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksRankingOutcomeMetric.Outcome as RankingOutcome

/**
 * Selects the Critical Restocks products. On the homepage it keeps the scores stored for the home feed in step with
 * the carousel: it stores the fresh DLV2 scores it ranked with, and on a timeout ranks with the stored scores that the
 * homepage cache lookup already read for this snapshot, so both surfaces order the same way without another Redis read.
 * It clears the retailer's entry on other failures, nothing scored, or a missing request id. With DLV2 ranking off the
 * feed doesn't read the entry, so it is left alone.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksSelectionProducer @Inject constructor(
    private val settings: Settings,
    private val metricsRecorder: CriticalRestocksSelectionMetricsRecorder,
    private val scoresCache: CriticalRestocksDlv2ScoresCache,
) : Producer {
    @Produces
    fun produces(
        eligibleCandidates: CriticalRestocksEligibleCandidates,
        dlv2Result: Result<CriticalRestocksDlv2Result>,
        homepageCacheLookup: Result<CriticalRestocksHomepageCacheLookup>,
    ): CriticalRestocksSelection? {
        return when (eligibleCandidates) {
            NotRequested -> null
            is CriticalRestocksEligibleCandidates.Suppressed -> {
                if (eligibleCandidates.failure != null) {
                    failed(
                        request = eligibleCandidates.request,
                        reason = eligibleCandidates.reason,
                        stage = eligibleCandidates.stage,
                        failure = eligibleCandidates.failure,
                    )
                } else {
                    suppressed(
                        request = eligibleCandidates.request,
                        reason = eligibleCandidates.reason,
                        stage = eligibleCandidates.stage,
                    )
                }
            }
            is Eligible -> selectEligible(eligibleCandidates, dlv2Result, homepageCacheLookup)
        }
    }

    private fun selectEligible(
        eligible: Eligible,
        dlv2Result: Result<CriticalRestocksDlv2Result>,
        homepageCacheLookup: Result<CriticalRestocksHomepageCacheLookup>,
    ): Selected {
        val request = eligible.request
        val thresholds = eligible.thresholds
        val candidates = eligible.candidates
        val scores = dlv2Scores(request, candidates, eligible.dueScoresComputedAt, thresholds, dlv2Result, homepageCacheLookup)
        val ranked = CriticalRestocksRanker.rank(candidates, scores, thresholds)
        val selected = if (request.uncapped) ranked else ranked.take(thresholds.cap)
        val rankingDebugInfo = if (request.returnRankingDebugInfo) {
            CriticalRestocksRankingDebugInfoBuilder.build(candidates, scores, ranked)
        } else {
            mapOf()
        }
        val treatment = settings.get(request.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_XP_RELAUNCH_261119)
        val arm = if (treatment) Arm.TREATMENT else Arm.CONTROL

        metricsRecorder.recordSelected(request = request, arm = arm)

        return Selected(
            arm = arm,
            products = selected.map { candidate ->
                SelectedProduct(
                    productToken = candidate.productToken,
                    brandToken = candidate.brandToken,
                    dueFinal = candidate.dueFinal,
                    pinned = false,
                    rankingDebugInfo = rankingDebugInfo[candidate.productToken],
                    dlv2Score = scores[candidate.productToken],
                )
            },
            dueScoresComputedAt = eligible.dueScoresComputedAt,
        )
    }

    private fun dlv2Scores(
        request: CriticalRestocksRequest,
        candidates: List<CriticalRestocksCandidate>,
        dueScoresComputedAt: DateTime,
        thresholds: CriticalRestocksThresholds,
        dlv2Result: Result<CriticalRestocksDlv2Result>,
        homepageCacheLookup: Result<CriticalRestocksHomepageCacheLookup>,
    ): Map<Token<PRODUCT>, Double> {
        val result = dlv2Result.getOrElse { failure ->
            metricsRecorder.recordFailure(request, CriticalRestocksStage.RANKING, failure)
            if (failure is RuntimeTimeoutException) {
                metricsRecorder.recordRanking(RankingOutcome.TIMEOUT)
                return (homepageCacheLookup.getOrNull() as? Miss)?.storedScores.orEmpty()
            }
            metricsRecorder.recordRanking(RankingOutcome.ERROR)
            scoresCache.clear(request.retailerToken, dueScoresComputedAt)
            return mapOf()
        }
        return when (result) {
            is CriticalRestocksDlv2Result.Scored -> {
                val scoredAny = candidates.any { it.productToken in result.scores }
                val outcome = if (scoredAny) RankingOutcome.DLV2 else RankingOutcome.DLV2_NO_SCORES
                metricsRecorder.recordRanking(outcome)
                if (scoredAny) {
                    val ttl = thresholds.dlv2ScoreCacheTtlMinutes
                        .takeIf { it > 0 }
                        ?.let { Duration.ofMinutes(it.toLong()) }
                    scoresCache.put(request.retailerToken, dueScoresComputedAt, result.scores, ttl)
                } else {
                    scoresCache.clear(request.retailerToken, dueScoresComputedAt)
                }
                result.scores
            }
            is CriticalRestocksDlv2Result.HomepageCached -> {
                metricsRecorder.recordRanking(RankingOutcome.DLV2_CACHED)
                result.scores
            }
            CriticalRestocksDlv2Result.NotUsed -> {
                metricsRecorder.recordRanking(RankingOutcome.DISABLED)
                mapOf()
            }
            CriticalRestocksDlv2Result.MissingRequestId -> {
                metricsRecorder.recordRanking(RankingOutcome.MISSING_REQUEST_ID)
                scoresCache.clear(request.retailerToken, dueScoresComputedAt)
                mapOf()
            }
            is CriticalRestocksDlv2Result.Cached -> result.scores
            CriticalRestocksDlv2Result.CacheMiss -> mapOf()
        }
    }

    private fun failed(
        request: CriticalRestocksRequest,
        reason: SuppressReason,
        stage: CriticalRestocksStage,
        failure: Throwable,
    ): Suppressed {
        metricsRecorder.recordFailure(request, stage, failure)
        return suppressed(request, reason, stage)
    }

    private fun suppressed(
        request: CriticalRestocksRequest,
        reason: SuppressReason,
        stage: CriticalRestocksStage,
    ): Suppressed {
        metricsRecorder.recordSuppressed(request, reason, stage)
        return Suppressed(reason)
    }
}
