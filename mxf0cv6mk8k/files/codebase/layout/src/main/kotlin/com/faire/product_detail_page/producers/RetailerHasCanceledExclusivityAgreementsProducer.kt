package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.RetailerHasCanceledExclusivityAgreements
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerHasCanceledExclusivityAgreementsProducer @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : Producer {
    @Produces
    @RetailerHasCanceledExclusivityAgreements
    fun produces(
        brandTokens: List<Token<BRAND>>,
        retailerToken: Token<RETAILER>?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Map<Token<BRAND>, Boolean> {
        if (shouldSkipExclusivityComputation || retailerToken == null) {
            return brandTokens.associateWith { false }
        }

        val canceledBrandTokens = transactor.callReplicaReadOnly { session ->
            ExclusivityAgreementQueries.findCancelledExclusivityAgreementBrandTokensAfter(
                session = session,
                retailerToken = retailerToken,
                brandTokens = brandTokens.toSet(),
                startAt = clock.currentDateTime().minusMonths(1),
            )
        }

        return brandTokens.associateWith { it in canceledBrandTokens }
    }
}
