package com.faire.brand_page_search_suggestions.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.RECENT_SEARCHES
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.SUGGESTION_TYPE_UNKNOWN
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.TRENDING
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.PRODUCT as PRODUCT_SUGGESTION

private const val RECENT_QUERY = "recent"
private const val TRENDING_QUERY = "trend"
private const val UNKNOWN_QUERY = "unk"
private const val ORPHAN_QUERY = "orphan"
private const val PRODUCT_TOKEN = "p_1"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionTypePartitionerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
        }
    }

    @Inject
    private lateinit var partitioner: BrandPageSearchSuggestionTypePartitioner

    @Test
    fun `partitions empty response into three empty lists`() {
        val result = partitioner.produce(GetBrandPageSearchSuggestionsSduiResponse())

        with(result) {
            assertThat(recentSearchSuggestions).isEmpty()
            assertThat(trendingSearchSuggestions).isEmpty()
            assertThat(productSearchSuggestions).isEmpty()
        }
    }

    @Test
    fun `partitions recent trending unknown and product`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = RECENT_QUERY, suggestionType = RECENT_SEARCHES),
                Suggestion(query = TRENDING_QUERY, suggestionType = TRENDING),
                Suggestion(query = UNKNOWN_QUERY, suggestionType = SUGGESTION_TYPE_UNKNOWN),
                Suggestion(productToken = PRODUCT_TOKEN, suggestionType = PRODUCT_SUGGESTION),
            ),
        )

        val result = partitioner.produce(response)

        assertThat(result.recentSearchSuggestions.map { it.query }).containsExactly(RECENT_QUERY)
        assertThat(result.trendingSearchSuggestions.map { it.query }).containsExactly(TRENDING_QUERY, UNKNOWN_QUERY)
        assertThat(result.productSearchSuggestions.single().productToken).isEqualTo(PRODUCT_TOKEN)
    }

    @Test
    fun `null suggestion type goes to trending`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = ORPHAN_QUERY)),
        )

        val result = partitioner.produce(response)

        assertThat(result.recentSearchSuggestions).isEmpty()
        assertThat(result.trendingSearchSuggestions.single().query).isEqualTo(ORPHAN_QUERY)
        assertThat(result.productSearchSuggestions).isEmpty()
    }
}
