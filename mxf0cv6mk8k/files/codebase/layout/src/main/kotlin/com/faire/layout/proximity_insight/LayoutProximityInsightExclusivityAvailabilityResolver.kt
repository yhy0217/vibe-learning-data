package com.faire.layout.proximity_insight

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraph
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proximity_insight.ProximityInsightExclusivityAvailabilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Answers from Layout's port of the PDP exclusivity state machine, [ExclusivityAgreementStateProducerGraph], so that
 * Layout and the monolith ask the one question the same way: is the state `AVAILABLE`.
 *
 * The graph reads the session's retailer, so a viewer that is not the session's retailer is answered false rather
 * than with someone else's state. The graph runs only when the exclusivity gate reaches this rung, which is why it is
 * called from here instead of flattened into the proximity insight graph, where it would run for every viewer.
 *
 * The answer is only as complete as Layout's replicas. Until EVA-1210 backfills `brand_exclusivity_minimums`, a brand
 * that opted out before the replica started has no row, and the state machine reads a missing row as opted in. See
 * the `proximity-insight-decision` spec.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutProximityInsightExclusivityAvailabilityResolver @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val exclusivityAgreementStateProducerGraph: ExclusivityAgreementStateProducerGraph,
) : ProximityInsightExclusivityAvailabilityResolver {
    override fun isExclusivityAvailable(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean {
        if (sessionDataProvider.get()?.retailerToken != retailerToken) return false

        return exclusivityAgreementStateProducerGraph.produces(brandToken)[brandToken] == State.AVAILABLE
    }
}
