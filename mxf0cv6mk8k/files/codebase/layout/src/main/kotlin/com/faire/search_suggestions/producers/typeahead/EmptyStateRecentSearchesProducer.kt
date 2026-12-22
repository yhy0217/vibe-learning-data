package com.faire.search_suggestions.producers.typeahead

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.QuerySuggestionsClient
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val MAX_RECENT_SEARCHES = 10

/**
 * Producer that fetches recent searches with timestamps for empty state suggestions.
 */
@Singleton
internal class EmptyStateRecentSearchesProducer @Inject constructor(
    private val querySuggestionsClient: QuerySuggestionsClient,
) : Producer {
    @Produces
    @EmptyStateRecentSearches
    fun produce(): List<RecentSearchWithTimestamp> {
        return querySuggestionsClient.getRetailerRecentSearchTerms()
            .recentSearchTermsWithTimestamps
            .take(MAX_RECENT_SEARCHES)
            .mapNotNull { recentSearch ->
                val searchTerm = recentSearch.searchTerm ?: return@mapNotNull null
                val timestamp = recentSearch.lastPerformedAtMillis ?: return@mapNotNull null
                RecentSearchWithTimestamp(
                    searchTerm = searchTerm,
                    timestampMillis = timestamp,
                )
            }
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FUNCTION)
internal annotation class EmptyStateRecentSearches
