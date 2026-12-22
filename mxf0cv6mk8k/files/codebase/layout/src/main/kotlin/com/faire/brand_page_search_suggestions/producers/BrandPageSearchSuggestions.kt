package com.faire.brand_page_search_suggestions.producers

import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion

internal data class BrandPageSearchSuggestions(
    val recentSearchSuggestions: List<Suggestion>,
    val trendingSearchSuggestions: List<Suggestion>,
    val productSearchSuggestions: List<Suggestion>,
)
