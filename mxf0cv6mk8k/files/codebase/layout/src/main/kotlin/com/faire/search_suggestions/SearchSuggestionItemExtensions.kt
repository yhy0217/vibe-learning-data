package com.faire.search_suggestions

import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant

fun List<SearchSuggestionItem>.withInferredReferrer(): List<SearchSuggestionItem> {
    return map { item ->
        if (item.surfaceToken != null) {
            item
        } else {
            item.copy(surfaceToken = item.variant.toReferrerType())
        }
    }
}

private fun ItemVariant?.toReferrerType(): SearchRequestReferrerType {
    return when (this) {
        ItemVariant.RECENT_SEARCH -> SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES
        ItemVariant.RECENT_BRAND -> SearchRequestReferrerType.SUGGESTIONS_BRANDS
        ItemVariant.SUGGESTED_SEARCH -> SearchRequestReferrerType.SUGGESTIONS_SEARCH_QUERIES
        ItemVariant.PRODUCT -> SearchRequestReferrerType.SUGGESTIONS_PRODUCTS
        ItemVariant.ITEM_VARIANT_UNKNOWN, null -> SearchRequestReferrerType.SEARCH_REQUEST_REFERRER_TYPE_UNKNOWN
    }
}
