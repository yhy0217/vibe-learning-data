package com.faire.search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.SearchSuggestionItem
import com.faire.search_suggestions.producers.typeahead.EmptyStateSearchSuggestionsProducerGraph
import com.faire.search_suggestions.producers.typeahead.EmptyStateSuggestionGroups
import com.faire.search_suggestions.producers.typeahead.TypeaheadSearchSuggestionsProducerGraph
import com.faire.search_suggestions.producers.typeahead.TypeaheadSuggestionGroups
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchSuggestionsFetcherTest {

    private val mockTypeaheadProducerGraph = mockk<TypeaheadSearchSuggestionsProducerGraph>()
    private val mockEmptyStateProducerGraph = mockk<EmptyStateSearchSuggestionsProducerGraph>()

    private val retailerToken = "r_test_retailer".toToken<RETAILER>()
    private val query = "candles"
    private val platform = Platform.WEB
    private val requestId = "test-request-id"

    private lateinit var fetcher: SearchSuggestionsFetcher

    @BeforeEach
    fun setUp() {
        fetcher = SearchSuggestionsFetcher(
            typeaheadSearchSuggestionsProducerGraph = mockTypeaheadProducerGraph,
            emptyStateSearchSuggestionsProducerGraph = mockEmptyStateProducerGraph,
        )
    }

    @Test
    fun `fetchForTypeahead delegates to typeahead producer graph`() {
        val expectedGroups = TypeaheadSuggestionGroups(
            mainItems = listOf(createMockItem("result1"), createMockItem("result2")),
            brandItems = listOf(createMockItem("brand1")),
        )
        every { mockTypeaheadProducerGraph.produce(null, query, platform, requestId) } returns expectedGroups

        val result = fetcher.fetchForTypeahead(null, query, platform, requestId)

        assertThat(result).isEqualTo(expectedGroups)
    }

    @Test
    fun `fetchForTypeahead returns empty groups when producer graph returns empty`() {
        val emptyGroups = TypeaheadSuggestionGroups(mainItems = listOf(), brandItems = listOf())
        every { mockTypeaheadProducerGraph.produce(any(), any<String>(), any(), any()) } returns emptyGroups

        val result = fetcher.fetchForTypeahead(null, query, platform, requestId)

        assertThat(result.mainItems).isEmpty()
        assertThat(result.brandItems).isEmpty()
    }

    @Test
    fun `fetchForEmptyState delegates to empty state producer graph`() {
        val expectedGroups = EmptyStateSuggestionGroups(
            mainItems = listOf(createMockItem("search1"), createMockItem("brand1")),
        )
        every { mockEmptyStateProducerGraph.produce(null, retailerToken, platform) } returns expectedGroups

        val result = fetcher.fetchForEmptyState(null, retailerToken, platform)

        assertThat(result).isEqualTo(expectedGroups)
    }

    @Test
    fun `fetchForEmptyState returns empty groups when producer graph returns empty`() {
        val emptyGroups = EmptyStateSuggestionGroups(mainItems = listOf())
        every { mockEmptyStateProducerGraph.produce(any(), any<Token<RETAILER>>(), any()) } returns emptyGroups

        val result = fetcher.fetchForEmptyState(null, retailerToken, platform)

        assertThat(result.mainItems).isEmpty()
    }

    private fun createMockItem(eventId: String): SearchSuggestionItem {
        return SearchSuggestionItem(eventId = eventId)
    }
}
