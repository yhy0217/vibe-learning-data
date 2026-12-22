package com.faire.brand_page_search_suggestions.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.RECENT_SEARCHES
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.SUGGESTION_TYPE_UNKNOWN
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.TRENDING
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.PRODUCT as PRODUCT_SUGGESTION

@Singleton
internal class BrandPageSearchSuggestionTypePartitioner @Inject constructor() : Producer {
    @Produces
    fun produce(response: GetBrandPageSearchSuggestionsSduiResponse): BrandPageSearchSuggestions {
        val recentSearches = mutableListOf<Suggestion>()
        val trendingSuggestions = mutableListOf<Suggestion>()
        val productSuggestions = mutableListOf<Suggestion>()
        for (suggestion in response.suggestions) {
            when (suggestion.suggestionType) {
                RECENT_SEARCHES -> recentSearches.add(suggestion)
                PRODUCT_SUGGESTION -> productSuggestions.add(suggestion)
                TRENDING,
                SUGGESTION_TYPE_UNKNOWN,
                null,
                -> trendingSuggestions.add(suggestion)
            }
        }
        return BrandPageSearchSuggestions(
            recentSearchSuggestions = recentSearches,
            trendingSearchSuggestions = trendingSuggestions,
            productSearchSuggestions = productSuggestions,
        )
    }
}
