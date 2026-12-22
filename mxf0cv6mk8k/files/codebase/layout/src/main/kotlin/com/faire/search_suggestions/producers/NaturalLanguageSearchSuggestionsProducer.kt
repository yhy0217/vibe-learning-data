package com.faire.search_suggestions.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.QuerySuggestionsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NaturalLanguageSearchSuggestionsProducer @Inject constructor(
    private val querySuggestionsClient: QuerySuggestionsClient,
) : Producer {
    @Produces
    fun produces(): List<String> {
        return querySuggestionsClient.getNaturalLanguageQuerySuggestions().suggestions
    }
}
