package com.faire.homepage.critical_restocks

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.AdminDelistedProductQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDelistedProductsProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    override val timeout: Duration = Duration.ofMillis(30)

    @Produces
    fun produces(dueScoreGate: Result<CriticalRestocksDueScoreGateResult>): CriticalRestocksDelistedProducts {
        val scored = dueScoreGate.getOrNull()
        if (scored !is CriticalRestocksDueScoreGateResult.Passed) return CriticalRestocksDelistedProducts(setOf())
        val delistedTokens = transactor.callReplicaReadOnly { session ->
            AdminDelistedProductQueries.findDelistedProductTokens(session, scored.candidateScores.keys)
        }
        return CriticalRestocksDelistedProducts(delistedTokens)
    }
}
