package com.faire.search.producers

import com.faire.core.session.SessionData
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchProductsSduiV2Response
import com.faire.search.QueryCorrection
import com.faire.search.SearchBrandsClient.SearchBrandsProductAwareResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchPageFilteredComponentsProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        @RequestId requestId: String,
        sessionData: SessionData?,
        pageTemplate: PageTemplateSelector.PageTemplateData,
        searchProductsRpcSduiResponse: SearchProductsRpcSduiResponse?,
        searchBrandsRpcResponse: SearchBrandsProductAwareResponse?,
        queryProductsRequest: QueryProductsRequest,
        processQueryTextResponse: ProcessQueryTextResponse,
        refinementCards: RefinementCardsByPlacement,
        missionSearchResults: List<MissionSearchResult>,
    ): SearchPageFilteredComponents {
        val searchResults = if (searchProductsRpcSduiResponse != null) {
            val updatedPageNumber = ProductSearchSduiPageNumberNormalizer.toClientFacingPageNumber(
                responsePageNumber = searchProductsRpcSduiResponse.paginationData?.pageNumber,
                isOneBasedPageNumber = queryProductsRequest.isOneBasedPageNumber,
            )

            SearchResults.ProductSearchResults(
                searchProductsRpcSduiResponse.copy(
                    paginationData = searchProductsRpcSduiResponse.paginationData?.copy(
                        pageNumber = updatedPageNumber,
                    ),
                ),
            )
        } else if (searchBrandsRpcResponse != null) {
            SearchResults.BrandSearchResults(searchBrandsRpcResponse)
        } else if (missionSearchResults.isNotEmpty()) {
            SearchResults.MissionSearchResults(missionSearchResults)
        } else {
            throw IllegalStateException(
                "No search results: searchProductsRpcSduiResponse, searchBrandsRpcResponse, " +
                    "and missionSearchResults are all empty/null",
            )
        }

        return SearchPageFilteredComponentsFactory.createSearchPageFilteredComponents(
            requestId = requestId,
            sessionData = sessionData,
            pageTemplate = pageTemplate,
            searchResults = searchResults,
            queryProductsRequest = queryProductsRequest,
            processQueryTextResponse = processQueryTextResponse,
            refinementCards = refinementCards,
            settings = settings,
        )
    }

    data class SearchPageFilteredComponents(
        val requestId: String,
        val pageTemplate: PageTemplateSelector.PageTemplateData,
        val searchResults: SearchResults,
        val queryProductsRequest: QueryProductsRequest,
        val englishQuery: String?,
        val queryCorrection: QueryCorrection?,
        val refinementCards: RefinementCardsByPlacement,
        val eligibleForGridEndRefinement: Boolean,
    )

    sealed interface SearchResults {
        data class ProductSearchResults(
            val response: SearchProductsRpcSduiResponse? = null,
            val v2Response: SearchProductsSduiV2Response? = null,
        ) : SearchResults
        data class BrandSearchResults(val response: SearchBrandsProductAwareResponse) : SearchResults
        data class MissionSearchResults(val results: List<MissionSearchResult>) : SearchResults
    }
}
