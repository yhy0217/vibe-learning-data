package com.faire.search_suggestions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchSuggestionItemExtensionsTest {
    @Test
    fun `withInferredReferrer assigns referrer type for each variant`() {
        val component1Items = listOf(
            SearchSuggestionItem(variant = ItemVariant.RECENT_SEARCH),
            SearchSuggestionItem(variant = ItemVariant.RECENT_BRAND),
            SearchSuggestionItem(variant = ItemVariant.SUGGESTED_SEARCH),
            SearchSuggestionItem(variant = ItemVariant.PRODUCT),
        )
        val component2Items = listOf(
            SearchSuggestionItem(variant = ItemVariant.SUGGESTED_SEARCH),
            SearchSuggestionItem(variant = ItemVariant.RECENT_SEARCH),
        )

        val result1 = component1Items.withInferredReferrer()
        val result2 = component2Items.withInferredReferrer()

        assertThat(result1.map { it.surfaceToken }).containsExactly(
            SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES,
            SearchRequestReferrerType.SUGGESTIONS_BRANDS,
            SearchRequestReferrerType.SUGGESTIONS_SEARCH_QUERIES,
            SearchRequestReferrerType.SUGGESTIONS_PRODUCTS,
        )
        assertThat(result2.map { it.surfaceToken }).containsExactly(
            SearchRequestReferrerType.SUGGESTIONS_SEARCH_QUERIES,
            SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES,
        )
    }

    @Test
    fun `withInferredReferrer preserves explicitly set surfaceToken`() {
        val items = listOf(
            SearchSuggestionItem(
                variant = ItemVariant.RECENT_BRAND,
                surfaceToken = SearchRequestReferrerType.SUGGESTIONS_RECENT_BRANDS,
            ),
        )

        val result = items.withInferredReferrer()

        assertThat(result.single().surfaceToken)
            .isEqualTo(SearchRequestReferrerType.SUGGESTIONS_RECENT_BRANDS)
    }

    @Test
    fun `withInferredReferrer handles empty list`() {
        assertThat(listOf<SearchSuggestionItem>().withInferredReferrer()).isEmpty()
    }
}
