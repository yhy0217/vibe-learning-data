package com.faire.brand_page_search_suggestions.producers

import com.faire.brand_page_search_suggestions.producers.BrandPageSearchSuggestionsEmptyStateResolver.isEmptyState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_AUTOCOMPLETE
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionsEmptyStateResolverTest {

    @Test
    fun `returns true when referrer type is empty state`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            referrerForSearch = SearchRequestReferrer(
                referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE,
            ),
        )

        assertThat(isEmptyState(response)).isTrue()
    }

    @Test
    fun `returns false when referrer type is autocomplete`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            referrerForSearch = SearchRequestReferrer(
                referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_AUTOCOMPLETE,
            ),
        )

        assertThat(isEmptyState(response)).isFalse()
    }

    @Test
    fun `returns false when referrer is null`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse()

        assertThat(isEmptyState(response)).isFalse()
    }
}
