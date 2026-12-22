package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Eligible
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Hit
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.NotUsed
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201
import com.faire.layout.LayoutEntitiesProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * Loads the eligible candidates DLV2 scores: the highest `due_final` orderable products, up to the retrieval bound,
 * in due order. Produces null when the request is suppressed, DLV2 ranking is off, or homepage cache already hit.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCandidateProductsProducer @Inject constructor(
    private val settings: Settings,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(50)

    @Produces
    fun produces(
        eligibleCandidates: CriticalRestocksEligibleCandidates,
        homepageCacheLookup: Result<CriticalRestocksHomepageCacheLookup>,
    ): CriticalRestocksCandidateProducts? {
        if (eligibleCandidates !is Eligible) return null
        val lookup = homepageCacheLookup.getOrNull()
        if (lookup == NotUsed || lookup is Hit) return null
        if (
            lookup == null &&
            !settings.get(eligibleCandidates.request.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201)
        ) {
            return null
        }

        val productTokens = eligibleCandidates.candidatesToScore()
        if (productTokens.isEmpty()) return null
        return CriticalRestocksCandidateProducts(layoutEntitiesProvider.getLayoutProducts(productTokens))
    }
}
