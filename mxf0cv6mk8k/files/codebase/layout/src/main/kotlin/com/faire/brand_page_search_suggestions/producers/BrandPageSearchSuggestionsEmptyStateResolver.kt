package com.faire.brand_page_search_suggestions.producers

import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE

internal object BrandPageSearchSuggestionsEmptyStateResolver {
    fun isEmptyState(response: GetBrandPageSearchSuggestionsSduiResponse): Boolean =
        response.referrerForSearch?.referrerType == SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE
}
