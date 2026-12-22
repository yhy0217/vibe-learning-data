package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksForSaleProductsProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(30)

    @Produces
    fun produces(dueScoreGate: Result<CriticalRestocksDueScoreGateResult>): CriticalRestocksForSaleProducts {
        val scored = dueScoreGate.getOrNull()
        if (scored !is CriticalRestocksDueScoreGateResult.Passed) return CriticalRestocksForSaleProducts(setOf())
        val forSaleTokens = transactor.callReplicaReadOnly { session ->
            CriticalRestocksQueries.findForSaleProductTokens(session, scored.candidateScores.keys)
        }
        return CriticalRestocksForSaleProducts(forSaleTokens)
    }
}
