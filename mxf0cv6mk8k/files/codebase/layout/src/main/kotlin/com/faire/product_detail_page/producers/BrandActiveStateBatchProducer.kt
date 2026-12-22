package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.persistence.BrandQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.BrandActiveState
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BRAND_ACTIVE_STATE_BATCH_SIZE = 500

@Singleton
internal class BrandActiveStateBatchProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    @BrandActiveState
    fun produces(
        @Batched(BRAND_ACTIVE_STATE_BATCH_SIZE) brandTokens: List<Token<BRAND>>,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Map<Token<BRAND>, Boolean> {
        if (shouldSkipExclusivityComputation || brandTokens.isEmpty()) {
            return mapOf()
        }

        val activeBrandTokens = transactor.callReplicaReadOnly { session ->
            BrandQueries.getActiveBrandTokensByTokens(session, brandTokens)
        }.toSet()

        return brandTokens.associateWith { it in activeBrandTokens }
    }
}
