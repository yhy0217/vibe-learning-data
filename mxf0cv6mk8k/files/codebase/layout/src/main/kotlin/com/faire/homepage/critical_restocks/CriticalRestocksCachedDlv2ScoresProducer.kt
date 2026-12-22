package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Looks up the DLV2 scores the homepage request stored in [CriticalRestocksDlv2ScoresCache] for the home feed. Only
 * looks when the homepage would have scored: past the due score gate with DLV2 ranking on.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCachedDlv2ScoresProducer @Inject constructor(
    private val settings: Settings,
    private val scoresCache: CriticalRestocksDlv2ScoresCache,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(50)

    @Produces
    fun produces(
        request: CriticalRestocksRequest?,
        dueScoreGate: Result<CriticalRestocksDueScoreGateResult>,
    ): CriticalRestocksCachedDlv2Scores {
        val passed = dueScoreGate.getOrNull() as? CriticalRestocksDueScoreGateResult.Passed
        if (request == null || passed == null) {
            return CriticalRestocksCachedDlv2Scores.NotLookedUp
        }
        if (!settings.get(request.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201)) {
            return CriticalRestocksCachedDlv2Scores.NotLookedUp
        }

        val scores = scoresCache.get(request.retailerToken, passed.computedAt)
            ?: return CriticalRestocksCachedDlv2Scores.Missing
        return CriticalRestocksCachedDlv2Scores.Found(scores)
    }
}
