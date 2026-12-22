package com.faire.retailers.insights

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.RetailerBrandInsightQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandUpdatesEntrypointDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) {
    fun hasAnyBrandUpdates(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            RetailerBrandInsightQueries.hasAvailableInsightsFromFollowedBrands(
                session = session,
                now = clock.currentDateTime(),
                retailerToken = retailerToken,
            )
        }
    }
}
