package com.faire.layout.brand_page

import com.faire.api.ApiException.Companion.badRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.RankingBoost
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SearchProductsFromBrandRequest
import com.faire.proto.logging.ProductContainerDefinition

internal object BrandPageFilteredComponentsRequestTranslator {
    fun toSearchProductsFromBrandRequest(
        request: GetBrandPageSDUIFilteredComponentsRequest,
        productContainerDefinition: ProductContainerDefinition? = null,
    ): SearchProductsFromBrandRequest {
        return SearchProductsFromBrandRequest(
            brandToken = request.brandToken,
            query = request.query,
            filterKeys = request.filterKeys,
            pageNumber = request.paginationData?.pageNumber,
            pageSize = request.paginationData?.pageSize,
            rankingBoost = request.rankingBoost?.let { toSearchRankingBoost(it) },
            referrer = request.referrer,
            returnRetrievalAndRankingDebugInfo = request.returnRetrievalAndRankingDebugInfo,
            productContainerDefinition = productContainerDefinition,
        )
    }

    private fun toSearchRankingBoost(rankingBoost: RankingBoost): SearchMakerProductsRequest.RankingBoost {
        return SearchMakerProductsRequest.RankingBoost(
            shouldUseSortingHint = rankingBoost.shouldUseSortingHint,
            sortBy = rankingBoost.sortBy?.toSearchSortBy(),
            selectedCategory = rankingBoost.selectedCategory,
            referrerCategory = rankingBoost.referrerCategory,
            referrerSearch = rankingBoost.referrerSearch,
            referrerFilters = rankingBoost.referrerFilters,
            referrerProducts = rankingBoost.referrerProducts,
        )
    }
}

private fun RankingBoost.SortBy.toSearchSortBy(): SearchMakerProductsRequest.SortBy? {
    return when (this) {
        RankingBoost.SortBy.SORT_BY_UNKNOWN -> null
        RankingBoost.SortBy.FEATURED,
        RankingBoost.SortBy.BRAND_ARRANGEMENT,
        RankingBoost.SortBy.NEWEST,
        RankingBoost.SortBy.RETAIL_PRICE_ASC,
        RankingBoost.SortBy.RETAIL_PRICE_DESC,
        -> throw badRequest(
            "rankingBoost.sortBy $name is a user-facing sort; pass it via filterKeys as sorting:${name.lowercase()}",
        )
        RankingBoost.SortBy.LAST_MODIFIED -> SearchMakerProductsRequest.SortBy.LAST_MODIFIED
        RankingBoost.SortBy.A_TO_Z -> SearchMakerProductsRequest.SortBy.A_TO_Z
        RankingBoost.SortBy.Z_TO_A -> SearchMakerProductsRequest.SortBy.Z_TO_A
        RankingBoost.SortBy.ACTIVE_FIRST -> SearchMakerProductsRequest.SortBy.ACTIVE_FIRST
        RankingBoost.SortBy.INACTIVE_FIRST -> SearchMakerProductsRequest.SortBy.INACTIVE_FIRST
        RankingBoost.SortBy.WHOLESALE_PRICE_DESC -> SearchMakerProductsRequest.SortBy.WHOLESALE_PRICE_DESC
        RankingBoost.SortBy.WHOLESALE_PRICE_ASC -> SearchMakerProductsRequest.SortBy.WHOLESALE_PRICE_ASC
        RankingBoost.SortBy.CATEGORIES -> SearchMakerProductsRequest.SortBy.CATEGORIES
        RankingBoost.SortBy.BOOST_PRODUCTS_QUERY -> SearchMakerProductsRequest.SortBy.BOOST_PRODUCTS_QUERY
        RankingBoost.SortBy.BOOST_NEW_PRODUCTS_QUERY -> SearchMakerProductsRequest.SortBy.BOOST_NEW_PRODUCTS_QUERY
        RankingBoost.SortBy.FILTER_KEYS -> SearchMakerProductsRequest.SortBy.FILTER_KEYS
        RankingBoost.SortBy.MOST_ORDERED_DESC -> SearchMakerProductsRequest.SortBy.MOST_ORDERED_DESC
        RankingBoost.SortBy.MOST_RECENT_ORDERED_DESC -> SearchMakerProductsRequest.SortBy.MOST_RECENT_ORDERED_DESC
        RankingBoost.SortBy.BESTSELLERS -> SearchMakerProductsRequest.SortBy.BESTSELLERS
    }
}
