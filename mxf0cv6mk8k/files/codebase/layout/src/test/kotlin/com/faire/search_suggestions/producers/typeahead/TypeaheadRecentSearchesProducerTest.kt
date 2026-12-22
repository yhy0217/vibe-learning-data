package com.faire.search_suggestions.producers.typeahead

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetRecentSearchTermsResponse
import com.faire.proto.data.RecentSearchTermWithTimestamp
import com.faire.search.QuerySuggestionsClient
import com.faire.search.SearchCoreSettings.TYPEAHEAD_RECENT_SEARCH_RETRIEVAL_LIMIT
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class TypeaheadRecentSearchesProducerTest {

    private val querySuggestionsClient = mockk<QuerySuggestionsClient>()
    private val settings = mockk<Settings>()

    @BeforeEach
    fun setUp() {
        every { settings.get(TYPEAHEAD_RECENT_SEARCH_RETRIEVAL_LIMIT) } returns 10
    }

    @Test
    fun `returns empty lists when query is empty`() {
        val result = createProducer().produce("")

        assertThat(result.displayRecentSearches).isEmpty()
        assertThat(result.retrievedRecentSearches).isEmpty()
    }

    @Test
    fun `returns recent searches with timestamps when provider populates them`() {
        every { querySuggestionsClient.getRetailerRecentSearchTerms(queryPrefix = "cand") } returns
            GetRecentSearchTermsResponse(
                recentSearchTerms = listOf("candles votives", "candles scented"),
                recentSearchTermsWithTimestamps = listOf(
                    RecentSearchTermWithTimestamp(searchTerm = "candles votives", lastPerformedAtMillis = 2000L),
                    RecentSearchTermWithTimestamp(searchTerm = "candles scented", lastPerformedAtMillis = 1000L),
                ),
            )

        val result = createProducer().produce("cand")

        assertThat(result.displayRecentSearches).containsExactly(
            RecentSearchWithTimestamp(searchTerm = "candles votives", timestampMillis = 2000L),
            RecentSearchWithTimestamp(searchTerm = "candles scented", timestampMillis = 1000L),
        )
        assertThat(result.retrievedRecentSearches).containsExactly(
            RecentSearchWithTimestamp(searchTerm = "candles votives", timestampMillis = 2000L),
            RecentSearchWithTimestamp(searchTerm = "candles scented", timestampMillis = 1000L),
        )
    }

    @Test
    fun `falls back to recentSearchTerms when provider has not yet populated timestamps`() {
        every { querySuggestionsClient.getRetailerRecentSearchTerms(queryPrefix = "cand") } returns
            GetRecentSearchTermsResponse(
                recentSearchTerms = listOf("candles votives", "candles scented"),
                recentSearchTermsWithTimestamps = listOf(),
            )

        val result = createProducer().produce("cand")

        assertThat(result.displayRecentSearches).containsExactly(
            RecentSearchWithTimestamp(searchTerm = "candles votives", timestampMillis = 0L),
            RecentSearchWithTimestamp(searchTerm = "candles scented", timestampMillis = 0L),
        )
        assertThat(result.retrievedRecentSearches).containsExactly(
            RecentSearchWithTimestamp(searchTerm = "candles votives", timestampMillis = 0L),
            RecentSearchWithTimestamp(searchTerm = "candles scented", timestampMillis = 0L),
        )
    }

    @Test
    fun `caps retrieved and displayed recent searches independently`() {
        val retrievalLimit = 4
        every { settings.get(TYPEAHEAD_RECENT_SEARCH_RETRIEVAL_LIMIT) } returns retrievalLimit
        every { querySuggestionsClient.getRetailerRecentSearchTerms(queryPrefix = "cand") } returns
            GetRecentSearchTermsResponse(
                recentSearchTermsWithTimestamps = (1..(retrievalLimit + 1)).map { index ->
                    RecentSearchTermWithTimestamp(
                        searchTerm = "candles $index",
                        lastPerformedAtMillis = index.toLong(),
                    )
                },
            )

        val result = createProducer().produce("cand")

        assertThat(result.displayRecentSearches.map { it.searchTerm })
            .containsExactly("candles 1", "candles 2", "candles 3")
        assertThat(result.retrievedRecentSearches.map { it.searchTerm })
            .containsExactlyElementsOf((1..retrievalLimit).map { "candles $it" })
    }

    @Test
    fun `returns empty lists when there are no recent searches at all`() {
        every { querySuggestionsClient.getRetailerRecentSearchTerms(queryPrefix = "cand") } returns
            GetRecentSearchTermsResponse(recentSearchTerms = listOf(), recentSearchTermsWithTimestamps = listOf())

        val result = createProducer().produce("cand")

        assertThat(result.displayRecentSearches).isEmpty()
        assertThat(result.retrievedRecentSearches).isEmpty()
    }

    private fun createProducer(): TypeaheadRecentSearchesProducer {
        return TypeaheadRecentSearchesProducer(querySuggestionsClient, settings)
    }
}
