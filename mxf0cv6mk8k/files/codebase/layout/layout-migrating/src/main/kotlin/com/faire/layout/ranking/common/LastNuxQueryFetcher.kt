package com.faire.layout.ranking.common

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.search.queryprocessing.QueryProcessResults
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LastNuxQueryFetcher @Inject internal constructor(
    private val streamingFeatureStore: StreamingFeatureStore,
) {
    fun getLastNuxQueryProcessResults(retailerToken: Token<RETAILER>?): QueryProcessResults? {
        return retailerToken?.let {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.SearchedQueries, retailerToken.id)
                ?.searchedQueries
                ?.firstOrNull()
                ?.query
        }?.let { QueryProcessResults.Companion.createSimpleQueryProcessResults(it) }
    }
}
