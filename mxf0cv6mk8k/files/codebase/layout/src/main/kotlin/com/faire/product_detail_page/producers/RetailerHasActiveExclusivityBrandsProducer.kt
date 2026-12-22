package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces whether the retailer holds any active exclusivity agreement.
 *
 * The monolith delegates to `RetailerExclusivityFetcher.retailerHasActiveExclusivityBrands`, which is in
 * `backend-exclusivity-program-api` and unreachable from Layout. Layout does not need it: the exclusivity
 * agreements are already replicated, and [ExclusivityAgreementQueries] already queries them for other callers.
 *
 * The two definitions of "active" were diffed rather than assumed, because a Layout counterpart existing does not
 * mean it agrees. They match exactly — the monolith's `activeExclusivityAgreementBaseCriteria` filters
 * `state IN (ACTIVE, PENDING)` plus the retailer, and Layout's query applies the same two filters. Neither
 * consults `startAt` or `endAt`, so no date handling is being dropped here.
 *
 * The monolith calls `.exists()` where this counts projected brand tokens; equivalent for a boolean, and reusing
 * the existing Layout query avoids a second near-identical criteria for callers to keep in step.
 */
@Singleton
internal class RetailerHasActiveExclusivityBrandsProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Boolean {
        if (shouldSkipExclusivityComputation) return false
        val retailerToken = sessionData.retailerToken ?: return false

        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findActiveExclusivityAgreementsBrandTokensForRetailer(
                session = session,
                retailerToken = retailerToken,
            ).isNotEmpty()
        }
    }
}
