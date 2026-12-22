package com.faire.search_suggestions

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.proto.data.GetSearchSuggestionsEmptyPageResponse
import com.faire.search_suggestions.producers.SearchSuggestionsEmptyPageComponentsProducerGraph
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@OpenForTesting
internal class SearchSuggestionsEmptyPageFetcher @Inject constructor(
    private val searchSuggestionsEmptyPageComponentsProducerGraph: SearchSuggestionsEmptyPageComponentsProducerGraph,
) {
    fun getSearchSuggestionsEmptyPage(
        retailerToken: Token<RETAILER>,
    ): GetSearchSuggestionsEmptyPageResponse {
        val requestId = ImpressionsRecorder.generateRequestId()
        return searchSuggestionsEmptyPageComponentsProducerGraph.produce(
            requestId = requestId,
            retailerToken = retailerToken,
        )
    }
}
