package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.DISABLED
import com.faire.layout.persistence.RetailerPosLinkQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Whether the retailer has an active POS link. The V1 relaunch runs on non-POS retailers only, and the selection
 * suppresses the carousel when the lookup fails, so a POS retailer is never assigned to the experiment. The lookup is
 * skipped when the feature is disabled so that disabled loads stay counted as disabled.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksPosLinkProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        request: CriticalRestocksRequest?,
        dueScoreGate: Result<CriticalRestocksDueScoreGateResult>,
    ): CriticalRestocksPosLink {
        val disabled = (dueScoreGate.getOrNull() as? CriticalRestocksDueScoreGateResult.Suppressed)?.reason == DISABLED
        if (request == null || disabled) return CriticalRestocksPosLink.NOT_LINKED
        val linked = transactor.callReplicaReadOnly { session ->
            RetailerPosLinkQueries.hasActiveLink(session, request.retailerToken)
        }
        return CriticalRestocksPosLink(linked)
    }
}
