package com.faire.search_suggestions.producers.typeahead

import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.languages.Language
import com.faire.search.QuerySuggestionsClient
import com.faire.search.SuggestionRankingResult
import com.faire.suggestions.SuggestionCandidateKey
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SuggestionRankingService @Inject constructor(
    private val querySuggestionsClient: QuerySuggestionsClient,
) {
    @Trace
    fun rankCandidates(
        candidates: List<SearchSuggestionItem>,
        prefix: String,
        language: Language,
        requestId: String,
        dedupeKeys: Map<SuggestionCandidateKey, String> = mapOf(),
    ): SuggestionRankingResult {
        return querySuggestionsClient.rankSuggestionCandidates(
            items = candidates,
            prefix = prefix,
            language = language,
            requestId = requestId,
            dedupeKeys = dedupeKeys,
        )
    }
}
