package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.homepage.critical_restocks.CriticalRestocksPurchaseGateResult.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksPurchaseGateResult.Passed
import com.faire.homepage.critical_restocks.CriticalRestocksPurchaseGateResult.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.SCORE_UNAVAILABLE
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksPurchaseGateProducer @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(30)

    @Produces
    fun produces(dueScoreGate: Result<CriticalRestocksDueScoreGateResult>): CriticalRestocksPurchaseGateResult {
        val scored = dueScoreGate.getOrElse { return Suppressed(SCORE_UNAVAILABLE) }
        if (scored is CriticalRestocksDueScoreGateResult.Suppressed) return Suppressed(scored.reason)
        if (scored !is CriticalRestocksDueScoreGateResult.Passed) return NotRequested

        val thresholds = scored.thresholds
        val now = clock.currentDateTime()
        val lastPurchaseByProduct = transactor.callReplicaReadOnly { session ->
            CriticalRestocksQueries.findLastPurchasesByProduct(
                session = session,
                retailerToken = scored.request.retailerToken,
                productTokens = scored.candidateScores.keys,
                orderedSince = now.minusMonths(thresholds.recencyMonths),
            )
        }

        val exclusionCutoff = now.minusHours(thresholds.recentOrderExclusionHours)
        val candidates = scored.candidateScores.mapNotNull { (productToken, dueFinal) ->
            val lastPurchase = lastPurchaseByProduct[productToken] ?: return@mapNotNull null
            if (lastPurchase.reorderedAfter(exclusionCutoff)) return@mapNotNull null
            CriticalRestocksCandidate(
                productToken = productToken,
                brandToken = scored.candidateBrands.getValue(productToken),
                dueFinal = dueFinal,
                lastOrderedAt = lastPurchase.lastOrderedAt,
            )
        }
        if (!scored.request.uncapped && !thresholds.meetsRenderGate(candidates.size)) {
            return Suppressed(BELOW_GATE)
        }

        return Passed(thresholds = thresholds, candidates = candidates)
    }
}
