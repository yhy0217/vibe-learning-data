package com.faire.search_suggestions.producers.typeahead

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.QuerySuggestionsClient
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val MAX_QUERY_SUGGESTIONS = 15

/**
 * Producer that fetches query suggestions for typeahead.
 * This runs in parallel with recent searches and brand suggestion fetching.
 */
@Singleton
internal class TypeaheadQuerySuggestionsProducer @Inject constructor(
    private val querySuggestionsClient: QuerySuggestionsClient,
) : Producer {
    @Produces
    @TypeaheadQuerySuggestions
    fun produce(query: String): List<String> {
        return querySuggestionsClient.getQuerySuggestions(query)
            .suggestedQueries
            .mapNotNull { it.suggestion }
            .take(MAX_QUERY_SUGGESTIONS)
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FUNCTION)
internal annotation class TypeaheadQuerySuggestions
