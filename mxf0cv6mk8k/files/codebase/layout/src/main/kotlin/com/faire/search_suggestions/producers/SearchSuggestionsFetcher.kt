package com.faire.search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.proto.data.LayoutElement.Platform
import com.faire.search_suggestions.producers.typeahead.EmptyStateSearchSuggestionsProducerGraph
import com.faire.search_suggestions.producers.typeahead.EmptyStateSuggestionGroups
import com.faire.search_suggestions.producers.typeahead.TypeaheadSearchSuggestionsProducerGraph
import com.faire.search_suggestions.producers.typeahead.TypeaheadSuggestionGroups
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches and builds typeahead search suggestions combining:
 * - Recent searches
 * - Brand suggestions
 * - Query suggestions
 *
 * Supports two modes:
 *
 * **Typeahead (with query)**: Sequential ordering
 * 1. Recent searches (up to 3)
 * 2. Brands (up to 3)
 * 3. Query suggestions (remaining slots)
 *
 * **Empty state (no query)**:
 * - Combine recent searches and brands, sorted by actual timestamp (most recent first)
 * - Ensure at least 2 brands appear in the first 8 slots
 */
@Singleton
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@OpenForTesting
internal class SearchSuggestionsFetcher @Inject constructor(
    private val typeaheadSearchSuggestionsProducerGraph: TypeaheadSearchSuggestionsProducerGraph,
    private val emptyStateSearchSuggestionsProducerGraph: EmptyStateSearchSuggestionsProducerGraph,
) {

    /**
     * Fetches and builds typeahead suggestions for when user has entered a query.
     *
     * @param query The search query entered by the user
     * @param platform The platform to determine max results
     * @return grouped suggestion items: main items (recent searches + query suggestions) and brand items
     */
    fun fetchForTypeahead(
        sessionData: SessionData?,
        query: String,
        platform: Platform,
        requestId: String,
    ): TypeaheadSuggestionGroups {
        return typeaheadSearchSuggestionsProducerGraph.produce(
            sessionData = sessionData,
            query = query,
            platform = platform,
            requestId = requestId,
        )
    }

    /**
     * Fetches and builds suggestions for empty state (no query).
     *
     * Merges recent searches and recent brand visits, sorted by actual timestamp (most recent first).
     * Ensures at least 2 brands appear in the first 8 slots.
     * @param retailerToken The retailer token for fetching recent brands
     * @param platform The platform to determine max results
     * @return ordered list of suggestion pills
     */
    fun fetchForEmptyState(
        sessionData: SessionData?,
        retailerToken: Token<RETAILER>,
        platform: Platform,
    ): EmptyStateSuggestionGroups {
        return emptyStateSearchSuggestionsProducerGraph.produce(
            sessionData = sessionData,
            retailerToken = retailerToken,
            platform = platform,
        )
    }
}
