package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.layout.exclusivity.ExclusivityAgreementRequestSummary
import com.faire.layout.persistence.ExclusivityAgreementRequestQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.ActiveExclusivityAgreementRequest
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces, per requested brand, the retailer's pending exclusivity agreement request with that brand. Brands with no
 * pending request are left out, as in the monolith.
 */
@Singleton
internal class ActiveExclusivityAgreementRequestBatchProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    @ActiveExclusivityAgreementRequest
    fun produces(
        brandTokens: Set<Token<BRAND>>,
        sessionData: SessionData,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Map<Token<BRAND>, ExclusivityAgreementRequestSummary> {
        if (shouldSkipExclusivityComputation) return mapOf()
        val retailerToken = sessionData.retailerToken ?: return mapOf()
        if (brandTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementRequestQueries.findPendingRequestStatesForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens,
            )
        }.mapValues { (brandToken, state) ->
            ExclusivityAgreementRequestSummary(brandToken = brandToken, state = state)
        }
    }
}
