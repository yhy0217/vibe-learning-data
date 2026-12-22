package com.faire.layout.brand_page.producers

import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.layout.brand_page.BrandPageFeedPagination
import com.faire.layout.brand_page.BrandPageFeedPagination.MAX_CATALOG_OFFSET
import com.faire.layout.brand_page.BrandPageFilteredComponentsRequestTranslator
import com.faire.layout.brand_page.BrandPageTrieWarmup
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout.search.BrandPageSearchRequestFlags
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.ResponsePaginationData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageFeedCatalogSearchProducer @Inject constructor(
    private val searchBrandProductsClient: SearchBrandProductsClient,
    private val trieWarmup: BrandPageTrieWarmup,
) : Producer {
    @Produces
    fun produces(
        context: LayoutCompilerContext,
        @PageSize pageSize: Long,
    ): SearchBrandProductsClient.SearchBrandProductResponse {
        val request = context.request as GetBrandPageSDUIFilteredComponentsRequest
        val translated = BrandPageFilteredComponentsRequestTranslator.toSearchProductsFromBrandRequest(request)
        val pageNumber = context.pageNumber?.toLong() ?: translated.pageNumber ?: 1L
        val requestId = context.requestId

        if (BrandPageFeedPagination.offsetExceedsWindow(pageNumber, pageSize)) {
            val emptyResponse = windowExceededResponse(
                pageNumber = pageNumber,
                pageSize = pageSize,
                requestId = requestId,
            )
            context.setCatalogPagination(
                pageNumber = emptyResponse.paginationData.pageNumber,
                pageSize = emptyResponse.paginationData.pageSize,
                totalResults = emptyResponse.paginationData.totalResults,
                pageCount = emptyResponse.paginationData.pageCount,
                cachedRequestId = null,
            )
            return emptyResponse
        }

        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken is required" }.toToken<BRAND>()
        trieWarmup.maybePublish(brandToken, pageNumber)

        val searchResponse = searchBrandProductsClient.searchBrandProducts(
            caller = Caller.BRAND_PAGE_FEED_CATALOG,
            brandToken = brandToken,
            retailerToken = context.sessionData.retailerToken,
            paginationData = RequestPaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
            ),
            query = translated.query,
            requestId = requestId,
            filterKeys = translated.filterKeys,
            includeSalesPaused = BrandPageSearchRequestFlags.INCLUDE_SALES_PAUSED,
            rankingBoost = translated.rankingBoost,
            returnRetrievalAndRankingDebugInfo = translated.returnRetrievalAndRankingDebugInfo == true,
            referrer = translated.referrer,
            returnSettingsToAssignOnGridView = BrandPageSearchRequestFlags.RETURN_SETTINGS_TO_ASSIGN_ON_GRID_VIEW,
            productContainerDefinition = BrandPageGridProductContainerResolver.resolve(request.surface)
                .productContainerDefinition,
        )
        context.setCatalogPagination(
            pageNumber = searchResponse.paginationData.pageNumber,
            pageSize = searchResponse.paginationData.pageSize,
            totalResults = searchResponse.paginationData.totalResults,
            pageCount = searchResponse.paginationData.pageCount,
            cachedRequestId = searchResponse.cachedRequestId,
        )
        context.addRetrievalDebugInfoQueries(
            searchResponse.retrievalAndRankingDebugInfo?.retrievalDebugInfo?.queries.orEmpty(),
        )
        return searchResponse
    }

    private fun windowExceededResponse(
        pageNumber: Long,
        pageSize: Long,
        requestId: String?,
    ): SearchBrandProductsClient.SearchBrandProductResponse {
        return SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = BrandPageFeedPagination.windowPageCount(pageSize),
                totalResults = MAX_CATALOG_OFFSET.toLong(),
            ),
            requestId = requestId,
        )
    }
}
