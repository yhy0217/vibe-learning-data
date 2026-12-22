package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.PageNumber
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout.brand_page.producers.qualifiers.RequestId
import com.faire.layout.brand_page.producers.qualifiers.ReturnRetrievalAndRankingDebugInfo
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.layout.search.BrandPageSearchRequestFlags
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SearchRequestReferrer
import com.faire.search.SearchBrandProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.search.client.utils.RequestPaginationData as SearchRequestPaginationData

@Singleton
internal class BrandProductSearchProducer @Inject constructor(
    private val searchBrandProductsClient: SearchBrandProductsClient,
) : Producer {
    @Produces
    fun produces(
        brandToken: Token<BRAND>,
        sessionData: SessionData,
        @PageNumber pageNumber: Long,
        @PageSize pageSize: Long,
        @SearchQuery query: String?,
        @FilterKeys filterKeys: List<String>,
        rankingBoost: SearchMakerProductsRequest.RankingBoost?,
        @ReturnRetrievalAndRankingDebugInfo returnRetrievalAndRankingDebugInfo: Boolean,
        referrer: SearchRequestReferrer?,
        @RequestId requestId: String,
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface?,
    ): SearchBrandProductsClient.SearchBrandProductResponse {
        return searchBrandProductsClient.searchBrandProducts(
            caller = Caller.BRAND_PRODUCT_SEARCH,
            brandToken = brandToken,
            retailerToken = sessionData.retailerToken,
            paginationData = SearchRequestPaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
            ),
            query = query,
            requestId = requestId,
            filterKeys = filterKeys,
            includeSalesPaused = BrandPageSearchRequestFlags.INCLUDE_SALES_PAUSED,
            rankingBoost = rankingBoost,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            referrer = referrer,
            returnSettingsToAssignOnGridView = BrandPageSearchRequestFlags.RETURN_SETTINGS_TO_ASSIGN_ON_GRID_VIEW,
            productContainerDefinition = BrandPageGridProductContainerResolver.resolve(surface).productContainerDefinition,
        )
    }
}
