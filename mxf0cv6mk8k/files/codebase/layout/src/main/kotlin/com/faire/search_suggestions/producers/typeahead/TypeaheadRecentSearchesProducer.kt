package com.faire.search_suggestions.producers.typeahead

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.QuerySuggestionsClient
import com.faire.search.SearchCoreSettings.TYPEAHEAD_RECENT_SEARCH_RETRIEVAL_LIMIT
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_DISPLAY_RECENT_SEARCHES = 3

internal data class TypeaheadRecentSearchesResult(
    val displayRecentSearches: List<RecentSearchWithTimestamp>,
    val retrievedRecentSearches: List<RecentSearchWithTimestamp>,
)

/**
 * Producer that fetches recent searches for typeahead suggestions.
 * Recent searches are prefix-matched against the query in the search service.
 */
@Singleton
internal class TypeaheadRecentSearchesProducer @Inject constructor(
    private val querySuggestionsClient: QuerySuggestionsClient,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produce(query: String): TypeaheadRecentSearchesResult {
        if (query.isEmpty()) {
            return TypeaheadRecentSearchesResult(listOf(), listOf())
        }
        val response = querySuggestionsClient.getRetailerRecentSearchTerms(queryPrefix = query)
        val retrievalLimit = settings.get(TYPEAHEAD_RECENT_SEARCH_RETRIEVAL_LIMIT)
        val withTimestamps = response.recentSearchTermsWithTimestamps
            .take(retrievalLimit)
            .mapNotNull { recentSearch ->
                val searchTerm = recentSearch.searchTerm ?: return@mapNotNull null
                val timestamp = recentSearch.lastPerformedAtMillis ?: return@mapNotNull null
                RecentSearchWithTimestamp(
                    searchTerm = searchTerm,
                    timestampMillis = timestamp,
                )
            }
        val retrievedRecentSearches =
            if (withTimestamps.isNotEmpty() || response.recentSearchTerms.isEmpty()) {
                withTimestamps
            } else {
                // TODO(SFX-268): Remove once GetRecentSearchTermsRpc's recentSearchTermsWithTimestamps
                // for prefix requests (#284667) has been live for a while.
                response.recentSearchTerms
                    .take(retrievalLimit)
                    .map { searchTerm -> RecentSearchWithTimestamp(searchTerm = searchTerm, timestampMillis = 0L) }
            }
        return TypeaheadRecentSearchesResult(
            displayRecentSearches = retrievedRecentSearches.take(MAX_DISPLAY_RECENT_SEARCHES),
            retrievedRecentSearches = retrievedRecentSearches,
        )
    }
}
