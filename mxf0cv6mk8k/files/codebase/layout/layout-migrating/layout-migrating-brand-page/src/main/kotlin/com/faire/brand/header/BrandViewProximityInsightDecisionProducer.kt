package com.faire.brand.header

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proximity_insight.ProximityInsightDecision
import com.faire.proximity_insight.ProximityInsightDecisionResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the proximity insight so the brand page's two exclusivity offers — the header badge
 * [BrandViewHeaderExclusivityTagProducer] builds and the promo card
 * [com.faire.brand.banner.BrandViewBannerPromoDisplayTextsProducer] assembles — can each be dropped for a viewer
 * whose proximity insight modal is about to make the same offer.
 *
 * This produces the decision rather than a ready-made boolean so the resolve — which does real I/O — runs in parallel
 * with the exclusivity lookup rather than ahead of it. The arm is read separately and late, by whichever consumer is
 * holding an offer, because reading it here would record an exposure for every viewer whose signal fired regardless
 * of whether they had an offer to lose.
 *
 * The result is discarded for viewers in any other exclusivity state. That is deliberate: paying for the resolve
 * unconditionally keeps it off the critical path. Viewers the kill switch excludes pay nothing anyway, because
 * [com.faire.proximity_insight.ProximityInsightDecisionResolver] reads it before it runs the graph.
 *
 * Only bind this on a surface that can actually show one of the two offers.
 * `BrandViewBannerProducerGraph` cannot, and uses `UnevaluatedProximityInsightDecisionProducer`
 * instead.
 */
@Singleton
class BrandViewProximityInsightDecisionProducer @Inject internal constructor(
    private val proximityInsightDecisionResolver: ProximityInsightDecisionResolver,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        sessionData: SessionData,
    ): ProximityInsightDecision {
        return proximityInsightDecisionResolver.resolve(brandToken, sessionData)
    }
}
