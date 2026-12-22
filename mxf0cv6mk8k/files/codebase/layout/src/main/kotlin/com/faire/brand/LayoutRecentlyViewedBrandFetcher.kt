package com.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.RetailerBrandVisitQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRecentlyViewedBrandFetcher @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : RecentlyViewedBrandFetcher {
    override fun fetchRecentlyViewedBrandTokens(retailerToken: Token<RETAILER>?): Set<Token<BRAND>> {
        if (retailerToken == null) return setOf()
        return transactor.callReplicaReadOnly { session ->
            RetailerBrandVisitQueries.getMostRecentVisitedBrandTokens(
                session = session,
                retailerToken = retailerToken,
                visitedAfter = clock.currentDateTime().minusDays(
                    RecentlyViewedBrandFetcher.DEFAULT_RECENTLY_REVIEWED_WINDOW_IN_DAYS,
                ),
            ).toSet()
        }
    }
}
