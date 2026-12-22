package com.faire.recommendations.recommenders.product.fetcher

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.recommendations.GenericRecommenderDataSourceFetcher
import com.faire.recommendations.RecommenderRetailer

/**
 * Retrieves products based on a catnav search
 */
interface CatNavSearchProductFetcher :
    GenericRecommenderDataSourceFetcher<RecommenderRetailer, Token<PRODUCT>> {

    /**
     * [Factory] is a factory interface for creating [CatNavSearchProductFetcher] instances
     */
    interface Factory {
        fun create(
            audience: RecommenderRetailer,
            data: CatNavSearchProductFetcherData,
        ): CatNavSearchProductFetcher
    }

    /**
     * [CatNavSearchProductFetcherData] is the data used in the [CatNavSearchProductFetcher]
     *
     * @param categoryPathIdentifier the path identifier of the searched category
     * @param filterKeys list of filters to be applied upon search
     */
    data class CatNavSearchProductFetcherData(
        val categoryPathIdentifier: String,
        val filterKeys: List<String> = listOf(),
    ) : GenericRecommenderDataSourceFetcher.FetcherData<RecommenderRetailer, Token<PRODUCT>>
}
