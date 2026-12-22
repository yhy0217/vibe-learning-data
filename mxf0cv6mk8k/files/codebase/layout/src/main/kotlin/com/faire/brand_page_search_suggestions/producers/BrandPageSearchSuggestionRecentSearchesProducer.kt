package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageSearchSuggestionRecentSearchesProducer @Inject constructor(
    private val itemFactory: BrandPageSearchSuggestionItemFactory,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        partitioned: BrandPageSearchSuggestions,
        response: GetBrandPageSearchSuggestionsSduiResponse,
        @Query query: String,
    ): List<SearchSuggestionItem> {
        val isEmptyState = BrandPageSearchSuggestionsEmptyStateResolver.isEmptyState(response)
        return itemFactory.createQueryItems(
            brandToken = brandToken,
            suggestions = partitioned.recentSearchSuggestions,
            query = query,
            variant = ItemVariant.RECENT_SEARCH,
            referrer = response.referrerForSearch,
            dismissable = isEmptyState,
        )
    }
}
