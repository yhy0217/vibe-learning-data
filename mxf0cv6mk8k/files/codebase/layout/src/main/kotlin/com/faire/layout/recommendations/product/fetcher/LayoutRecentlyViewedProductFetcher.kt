package com.faire.layout.recommendations.product.fetcher

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.http.safeExecute
import com.faire.core.time.Clock
import com.faire.layout.recommendations.recentlyViewedProductTokens
import com.faire.persistence.Transactor
import com.faire.proto.data.CustomProductSearchCatNavRequest
import com.faire.proto.data.CustomProductSearchCatNavResponse
import com.faire.proto.data.SearchServiceClient
import com.faire.recommendations.RecommenderAudience
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.fetcher.RecentlyViewedProductFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val RECENTLY_VIEWED_LOOKBACK_DAYS = 30

internal class LayoutRecentlyViewedProductFetcher(
    private val transactor: Transactor,
    private val clock: Clock,
    private val searchServiceClient: SearchServiceClient,
    private val retailer: RecommenderRetailer,
    private val viewedAfter: DateTime?,
    private val maxResults: Int,
    private val searchableProductAttributeValues: List<String>,
) : RecentlyViewedProductFetcher {
    override fun fetchDataSource(
        sourceName: String,
    ): List<Token<PRODUCT>> {
        val recentlyViewedProductTokens = transactor.callReplicaReadOnly { session ->
            session.recentlyViewedProductTokens(
                retailerToken = retailer.token,
                lookBackStartAt = viewedAfter
                    ?: clock.currentDateTime().minusDays(RECENTLY_VIEWED_LOOKBACK_DAYS),
                maxResults = maxResults,
            )
                .map { it.productToken.id }
        }

        if (searchableProductAttributeValues.isEmpty()) {
            return recentlyViewedProductTokens.map { it.toToken() }
        }

        if (recentlyViewedProductTokens.isEmpty()) return listOf()

        // Fetch Hub themed recently Reviewed Products
        val request = CustomProductSearchCatNavRequest(
            retailerToken = retailer.token.id,
            productTokensToInclude = recentlyViewedProductTokens,
            searchableProductAttributeValues = searchableProductAttributeValues,
        )
        val response = searchServiceClient.CustomProductSearchCatNav()
            .safeExecute(request) { _, _ ->
                CustomProductSearchCatNavResponse(productTokens = listOf())
            }

        val recentlyViewedProductIndexMap = recentlyViewedProductTokens.withIndex()
            .associate { it.value to it.index }

        return response.productTokens
            .sortedBy { recentlyViewedProductIndexMap[it] }
            .map { it.toToken() }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val transactor: Transactor,
        private val clock: Clock,
        private val searchServiceClient: SearchServiceClient,
    ) : RecentlyViewedProductFetcher.Factory {
        override fun create(
            audience: RecommenderAudience,
            data: RecentlyViewedProductFetcher.RecentlyViewedProductFetcherData,
        ): RecentlyViewedProductFetcher {
            require(audience is RecommenderRetailer) { "RecentlyViewedProductFetcher requires a logged-in retailer" }
            return LayoutRecentlyViewedProductFetcher(
                transactor = transactor,
                clock = clock,
                searchServiceClient = searchServiceClient,
                retailer = audience,
                viewedAfter = data.viewedAfter,
                maxResults = data.maxResults,
                searchableProductAttributeValues = data.searchableProductAttributeValues,
            )
        }
    }
}
