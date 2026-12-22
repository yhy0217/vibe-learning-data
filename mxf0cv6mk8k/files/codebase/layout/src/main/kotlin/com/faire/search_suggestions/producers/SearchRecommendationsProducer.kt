package com.faire.search_suggestions.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.SearchSuggestionResponse
import com.faire.search.QuerySuggestionsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchRecommendationsProducer @Inject constructor(
    private val querySuggestionsClient: QuerySuggestionsClient,
) : Producer {
    @Produces
    fun produces(): List<SearchSuggestionResponse.SearchRecommendation> {
        return querySuggestionsClient.getSearchRecommendations().searchRecommendations
    }
}
