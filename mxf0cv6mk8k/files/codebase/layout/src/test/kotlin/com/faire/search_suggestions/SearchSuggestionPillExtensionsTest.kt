package com.faire.search_suggestions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionPill
import com.faire.proto.data.SearchSuggestionPill.PillVariant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchSuggestionPillExtensionsTest {
    @Test
    fun `withInferredReferrer assigns referrer type for each pill variant`() {
        val pills = listOf(
            SearchSuggestionPill(variant = PillVariant.RECENT_SEARCH),
            SearchSuggestionPill(variant = PillVariant.RECENT_BRAND),
            SearchSuggestionPill(variant = PillVariant.TRENDING_SEARCH),
            SearchSuggestionPill(variant = PillVariant.SUGGESTED_SEARCH),
            SearchSuggestionPill(variant = PillVariant.PRODUCT),
        )

        val result = pills.withInferredReferrer()

        assertThat(result.map { it.surfaceToken }).containsExactly(
            SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES,
            SearchRequestReferrerType.SUGGESTIONS_RECENT_BRANDS,
            SearchRequestReferrerType.SUGGESTIONS_TRENDING_SEARCHES,
            SearchRequestReferrerType.SUGGESTIONS_SEARCH_QUERIES,
            SearchRequestReferrerType.SUGGESTIONS_PRODUCTS,
        )
    }
}
