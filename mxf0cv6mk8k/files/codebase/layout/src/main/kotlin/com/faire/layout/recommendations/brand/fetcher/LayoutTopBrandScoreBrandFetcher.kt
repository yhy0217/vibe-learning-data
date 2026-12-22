package com.faire.layout.recommendations.brand.fetcher

import com.faire.address.getCountryGroups
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.brand.fetcher.TopBrandScoreBrandFetcher
import com.faire.search.SearchBrandsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SearchFilterKeys
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TOP_BRAND_SCORE_SEARCH_PAGE_NUMBER = 1L
private const val TOP_BRAND_SCORE_SEARCH_PAGE_SIZE = 500L

/**
 * [LayoutTopBrandScoreBrandFetcher] fetches brands under a category path using search service.
 */
internal class LayoutTopBrandScoreBrandFetcher(
    private val searchBrandsClient: SearchBrandsClient,
    private val retailer: RecommenderRetailer,
    private val categoryPathIdentifier: String,
) : TopBrandScoreBrandFetcher {
    override fun fetchDataSource(
        sourceName: String,
    ): List<Token<BRAND>> {
        val countryGroups = retailer.country.getCountryGroups()
        val filterKeys = countryGroups.map { SearchFilterKeys.basedInKey(it) }

        return searchBrandsClient.fetchBrands(
            paginationData = RequestPaginationData(
                pageNumber = TOP_BRAND_SCORE_SEARCH_PAGE_NUMBER,
                pageSize = TOP_BRAND_SCORE_SEARCH_PAGE_SIZE,
            ),
            retailerToken = retailer.token,
            filterKeys = filterKeys,
            categoryPathIdentifier = categoryPathIdentifier,
        ).brandTokens
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val searchBrandsClient: SearchBrandsClient,
    ) : TopBrandScoreBrandFetcher.Factory {
        override fun create(
            audience: RecommenderRetailer,
            data: TopBrandScoreBrandFetcher.TopBrandScoreBrandFetcherData,
        ): TopBrandScoreBrandFetcher {
            return LayoutTopBrandScoreBrandFetcher(
                searchBrandsClient = searchBrandsClient,
                retailer = audience,
                categoryPathIdentifier = data.categoryPathIdentifier,
            )
        }
    }
}
