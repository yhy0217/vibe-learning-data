package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.exclusivity.ExclusivityAgreementSummary
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.product_detail_page.producers.qualifiers.UnsettledExclusivityAgreement
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class UnsettledExclusivityAgreementProducer @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : Producer {
    @Produces
    @UnsettledExclusivityAgreement
    fun produces(
        brandTokens: List<Token<BRAND>>,
        retailerToken: Token<RETAILER>?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Map<Token<BRAND>, ExclusivityAgreementSummary> {
        if (shouldSkipExclusivityComputation || retailerToken == null) {
            return mapOf()
        }

        return transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findUnsettledExclusivityAgreementsForRetailer(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens.toSet(),
                now = clock.currentDateTime(),
            ).map(::ExclusivityAgreementSummary)
        }.associateBy { agreement -> agreement.brandToken }
    }
}
