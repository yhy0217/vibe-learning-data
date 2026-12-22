package com.faire.search.producers

import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.search.SearchBrandsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.SearchSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val SEARCH_SOURCE = SearchSource.QUERY_BRANDS_PRODUCT_AWARE

@Singleton
internal class SearchBrandsProductAwareHitsProducer @Inject constructor(
    private val searchBrandsClient: SearchBrandsClient,
) : Producer {
    @Produces
    fun produces(
        processQueryTextResponse: ProcessQueryTextResponse,
        filterKeys: List<String>,
        pageNumber: Long,
        @PageSize pageSize: Long,
        @EnableBrandOffFaireQueryRewrite enableBrandOffFaireQueryRewrite: Boolean,
        imageId: String?,
        referrerType: SearchRequestReferrerType?,
        @RequestId requestId: String,
        resultType: SearchPageResultType,
        sessionData: SessionData?,
    ): SearchBrandsClient.SearchBrandsProductAwareResponse? {
        if (resultType != SearchPageResultType.BRAND_RESULTS) {
            return null
        }
        val paginationData = RequestPaginationData(
            pageNumber = pageNumber,
            pageSize = pageSize,
        )

        val response = searchBrandsClient.fetchBrandsProductAwareHits(
            requestId = requestId,
            paginationData = paginationData,
            filterKeys = filterKeys,
            enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
            imageId = imageId,
            referrer = referrerType?.let {
                SearchRequestReferrer(referrerType = it)
            },
            processQueryTextResponse = processQueryTextResponse,
            searchSource = SEARCH_SOURCE,
            retailerToken = sessionData?.retailerToken,
            returnSettingsToAssignOnResultsView = true,
        )

        return response
    }
}
