package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Eligible
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Hit
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Miss
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.NotUsed
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Checks [CriticalRestocksDlv2ScoresCache] before candidate product/brand protos are loaded, so homepage cache hits
 * skip entity fetching and inference completely.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksHomepageCacheLookupProducer @Inject constructor(
    private val settings: Settings,
    private val scoresCache: CriticalRestocksDlv2ScoresCache,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(50)

    @Produces
    fun produces(eligibleCandidates: CriticalRestocksEligibleCandidates): CriticalRestocksHomepageCacheLookup {
        if (eligibleCandidates !is Eligible) return NotUsed
        if (!settings.get(eligibleCandidates.request.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201)) {
            return NotUsed
        }

        val cached = scoresCache.get(
            eligibleCandidates.request.retailerToken,
            eligibleCandidates.dueScoresComputedAt,
        ) ?: return Miss()
        if (eligibleCandidates.thresholds.dlv2ScoreCacheTtlMinutes <= 0) return Miss(cached)
        val requiredTokens = eligibleCandidates.candidatesToScore()
        return if (requiredTokens.all { it in cached }) Hit(cached) else Miss(cached)
    }
}
