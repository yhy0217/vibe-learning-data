package com.faire.search_suggestions

import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionPill
import com.faire.proto.data.SearchSuggestionPill.PillVariant

fun List<SearchSuggestionPill>.withInferredReferrer(): List<SearchSuggestionPill> {
    return map { pill ->
        pill.copy(surfaceToken = pill.variant.toReferrerType())
    }
}

private fun PillVariant?.toReferrerType(): SearchRequestReferrerType {
    return when (this) {
        PillVariant.RECENT_SEARCH -> SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES
        PillVariant.RECENT_BRAND -> SearchRequestReferrerType.SUGGESTIONS_RECENT_BRANDS
        PillVariant.TRENDING_SEARCH -> SearchRequestReferrerType.SUGGESTIONS_TRENDING_SEARCHES
        PillVariant.SUGGESTED_SEARCH -> SearchRequestReferrerType.SUGGESTIONS_SEARCH_QUERIES
        PillVariant.PRODUCT -> SearchRequestReferrerType.SUGGESTIONS_PRODUCTS
        PillVariant.PILL_VARIANT_UNKNOWN, null -> SearchRequestReferrerType.SEARCH_REQUEST_REFERRER_TYPE_UNKNOWN
    }
}
