package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.homepage.critical_restocks.CriticalRestocksDueScoreGateResult.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksDueScoreGateResult.Passed
import com.faire.homepage.critical_restocks.CriticalRestocksDueScoreGateResult.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.DISABLED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.NO_SCORES
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.SCORE_STALE
import com.faire.layout.CriticalRestocksThresholds
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_CONFIG
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.recommendations.data_providers.CrEarlyCandidatesDynamoBackedDataProvider
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDueScoreGateProducer @Inject constructor(
    private val settings: Settings,
    private val clock: Clock,
    private val crEarlyCandidatesProvider: CrEarlyCandidatesDynamoBackedDataProvider,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(50)

    @Produces
    fun produces(request: CriticalRestocksRequest?): CriticalRestocksDueScoreGateResult {
        if (request == null) return NotRequested

        if (!settings.get(request.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014)) {
            return Suppressed(DISABLED)
        }

        val thresholds = CriticalRestocksThresholds.from(settings.get(HOMEPAGE_CRITICAL_RESTOCKS_CONFIG))
        val candidates = crEarlyCandidatesProvider.getCandidates(request.retailerToken)
        if (candidates.products.isEmpty()) return Suppressed(NO_SCORES)

        val computedAt = candidates.computedAt ?: return Suppressed(SCORE_STALE)
        if (computedAt.isBefore(clock.currentDateTime().minusHours(thresholds.maxScoreAgeHours))) {
            return Suppressed(SCORE_STALE)
        }

        val maxCandidates = if (request.uncapped) Int.MAX_VALUE else CriticalRestocksEarlyRetriever.lookupBound(thresholds)
        val retrieved = CriticalRestocksEarlyRetriever.retrieve(candidates.products, thresholds, maxCandidates)
        if (!request.uncapped && !thresholds.meetsRenderGate(retrieved.size)) return Suppressed(BELOW_GATE)

        return Passed(
            request = request,
            thresholds = thresholds,
            computedAt = computedAt,
            candidateScores = retrieved.mapValues { (_, product) -> product.dueFinal },
            candidateBrands = retrieved.mapValues { (_, product) -> product.brandToken },
        )
    }
}
