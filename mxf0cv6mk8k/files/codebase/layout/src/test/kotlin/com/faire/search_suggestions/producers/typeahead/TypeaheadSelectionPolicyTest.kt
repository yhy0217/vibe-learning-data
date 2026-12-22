package com.faire.search_suggestions.producers.typeahead

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.suggestions.SuggestionCandidateKey.Companion.candidateKey
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val MOBILE_MAX_RESULTS = 13

private val POST_RANKING_TYPE_CAPS = TypeaheadHeteroPostRankingTypeCaps(
    recentSearchCap = 5,
    querySuggestionCap = 10,
    brandCap = 5,
)

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class TypeaheadSelectionPolicyTest {

    @ParameterizedTest(name = "recents={0} brands={1} independentBrandCap={2} -> {3} query slots")
    @CsvSource(
        // Control counts brands against the shared budget; 3,0 also shows the hard cap of 8 applying.
        "3, 5, false, 5",
        "3, 0, false, 8",
        // Treatment gives recents and queries their own budget of 6, so brands no longer matter.
        "3, 5, true, 3",
        "3, 0, true, 3",
    )
    fun `resolves query slots per arm`(
        recents: Int,
        brands: Int,
        independentBrandCap: Boolean,
        expectedSlots: Int,
    ) {
        val slots = TypeaheadQuerySlotResolver.resolve(
            selectedRecentCount = recents,
            selectedBrandCount = brands,
            maxResults = MOBILE_MAX_RESULTS,
            independentBrandCap = independentBrandCap,
        )

        assertThat(slots).isEqualTo(expectedSlots)
    }

    @Test
    fun `legacy splits brands out and keeps source order, ignoring scores and the retrieved pool`() {
        val recent = item(ItemVariant.RECENT_SEARCH, "recent")
        val brand = item(ItemVariant.RECENT_BRAND, "b_brand")
        val queryItem = item(ItemVariant.SUGGESTED_SEARCH, "query")
        val overflow = item(ItemVariant.SUGGESTED_SEARCH, "overflow")

        val selection = TypeaheadSelectionPolicy.Legacy.select(
            recents = listOf(recent),
            brands = listOf(brand),
            queries = listOf(queryItem),
            retrieved = listOf(candidate(overflow, "overflow"), candidate(queryItem, "query")),
            maxResults = MOBILE_MAX_RESULTS,
            // Scores that would reverse the order, and an overflow candidate that outscores everything.
            scores = mapOf(
                overflow.candidateKey() to 1.0,
                queryItem.candidateKey() to 0.9,
                recent.candidateKey() to 0.1,
            ),
        )

        with(selection) {
            assertThat(mainItems.map { it.eventId }).containsExactly("recent", "query")
            assertThat(brandItems.map { it.eventId }).containsExactly("b_brand")
            assertThat(needsRawQueryFallback).isFalse()
        }
    }

    @Test
    fun `legacy does not request the raw query fallback when only brands matched`() {
        val selection = TypeaheadSelectionPolicy.Legacy.select(
            recents = listOf(),
            brands = listOf(item(ItemVariant.RECENT_BRAND, "b_brand")),
            queries = listOf(),
            retrieved = listOf(),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(),
        )

        // mainItems is empty but the user still sees the Brands group, so a raw query pill would be spurious.
        with(selection) {
            assertThat(mainItems).isEmpty()
            assertThat(needsRawQueryFallback).isFalse()
        }
    }

    @Test
    fun `heterogeneous draws from the retrieved pool, ordered by score, unscored last, brands after queries`() {
        val overflow = item(ItemVariant.SUGGESTED_SEARCH, "overflow")
        val brand = item(ItemVariant.RECENT_BRAND, "b_candleco")
        val zeroScored = item(ItemVariant.SUGGESTED_SEARCH, "zeroScored")
        val unscored = item(ItemVariant.SUGGESTED_SEARCH, "unscored")

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            // Nothing is offered as display-capped, so anything selected came from the pool.
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = listOf(
                candidate(unscored, "unscored"),
                candidate(zeroScored, "zeroScored"),
                candidate(brand, "Candle Co"),
                candidate(overflow, "overflow"),
            ),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(
                overflow.candidateKey() to 1.0,
                brand.candidateKey() to 0.9,
                zeroScored.candidateKey() to 0.0,
            ),
        )

        with(selection) {
            assertThat(mainItems.map { it.eventId })
                .containsExactly("overflow", "zeroScored", "unscored", "b_candleco")
            assertThat(brandItems).isEmpty()
        }
    }

    @Test
    fun `heterogeneous renders a repeated suggestion text once`() {
        // The query service can return the same suggestion twice, giving two candidates that share a
        // (variant, eventId) key, so the survivor cannot be identified by key alone.
        val first = item(ItemVariant.SUGGESTED_SEARCH, "candles")
        val second = item(ItemVariant.SUGGESTED_SEARCH, "candles")

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = listOf(candidate(first, "candles"), candidate(second, "candles")),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(first.candidateKey() to 0.5),
        )

        assertThat(selection.mainItems.map { it.eventId }).containsExactly("candles")
    }

    @Test
    fun `heterogeneous keeps two brands that share a name`() {
        // Distinct tokens mean distinct brand pages, so collapsing them would hide a shoppable result.
        val first = item(ItemVariant.RECENT_BRAND, "b_candleco_one")
        val second = item(ItemVariant.RECENT_BRAND, "b_candleco_two")

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = listOf(candidate(first, "Candle Co"), candidate(second, "Candle-Co")),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(first.candidateKey() to 0.9, second.candidateKey() to 0.5),
        )

        assertThat(selection.mainItems.map { it.eventId })
            .containsExactly("b_candleco_one", "b_candleco_two")
    }

    @Test
    fun `heterogeneous takes at most maxResults after scoring`() {
        val retrieved = (1..20).map { index ->
            val item = item(ItemVariant.SUGGESTED_SEARCH, "q$index")
            candidate(item, "q$index") to (index.toDouble())
        }
        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = retrieved.map { it.first },
            maxResults = 15,
            scores = retrieved.associate { it.first.key to it.second },
        )

        assertThat(selection.mainItems.map { it.eventId })
            .containsExactlyElementsOf((20 downTo 6).map { "q$it" })
    }

    @Test
    fun `heterogeneous post-ranking type caps drop excess queries without backfilling from rank 16+`() {
        val queries = (1..20).map { index ->
            val item = item(ItemVariant.SUGGESTED_SEARCH, "q$index")
            candidate(item, "q$index") to index.toDouble()
        }

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = queries.map { it.first },
            maxResults = 15,
            scores = queries.associate { it.first.key to it.second },
            postRankingTypeCaps = POST_RANKING_TYPE_CAPS,
        )

        assertThat(selection.mainItems.map { it.eventId })
            .containsExactlyElementsOf((20 downTo 11).map { "q$it" })
    }

    @Test
    fun `heterogeneous post-ranking type caps drop the weakest over-cap queries and keep relative order`() {
        val recents = listOf(
            candidate(item(ItemVariant.RECENT_SEARCH, "r_high"), "r_high"),
            candidate(item(ItemVariant.RECENT_SEARCH, "r_low"), "r_low"),
        )
        val queries = (1..12).map { index ->
            candidate(item(ItemVariant.SUGGESTED_SEARCH, "q$index"), "q$index")
        }
        val brand = candidate(item(ItemVariant.RECENT_BRAND, "b1"), "b1")
        val overflowQuery = candidate(item(ItemVariant.SUGGESTED_SEARCH, "q_overflow"), "q_overflow")
        val scores = mapOf(
            recents[0].key to 20.0,
            recents[1].key to 19.0,
        ) + queries.mapIndexed { index, candidate ->
            candidate.key to (18.0 - index)
        }.toMap() + mapOf(
            brand.key to 6.0,
            overflowQuery.key to 5.5,
        )

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = recents + queries + listOf(brand, overflowQuery),
            maxResults = 15,
            scores = scores,
            postRankingTypeCaps = POST_RANKING_TYPE_CAPS,
        )

        assertThat(selection.mainItems.map { it.eventId }).containsExactly(
            "r_high",
            "r_low",
            "q1",
            "q2",
            "q3",
            "q4",
            "q5",
            "q6",
            "q7",
            "q8",
            "q9",
            "q10",
            "b1",
        )
    }

    @Test
    fun `heterogeneous brands below queries keeps ranked order within groups`() {
        val recent = candidate(item(ItemVariant.RECENT_SEARCH, "r1"), "r1")
        val highBrand = candidate(item(ItemVariant.RECENT_BRAND, "b_high"), "High Brand")
        val highQuery = candidate(item(ItemVariant.SUGGESTED_SEARCH, "q_high"), "q_high")
        val lowBrand = candidate(item(ItemVariant.RECENT_BRAND, "b_low"), "Low Brand")
        val lowQuery = candidate(item(ItemVariant.SUGGESTED_SEARCH, "q_low"), "q_low")

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = listOf(recent, highBrand, highQuery, lowBrand, lowQuery),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(
                highBrand.key to 0.9,
                highQuery.key to 0.8,
                lowBrand.key to 0.6,
                lowQuery.key to 0.5,
                recent.key to 0.1,
            ),
        )

        assertThat(selection.mainItems.map { it.eventId })
            .containsExactly("q_high", "q_low", "r1", "b_high", "b_low")
    }

    @Test
    fun `heterogeneous keeps a query and a brand with the same text`() {
        val brand = item(ItemVariant.RECENT_BRAND, "b_candleco")
        val query = item(ItemVariant.SUGGESTED_SEARCH, "candle co")

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = listOf(candidate(brand, "Candle Co"), candidate(query, "candle co")),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(brand.candidateKey() to 0.9, query.candidateKey() to 0.8),
        )

        assertThat(selection.mainItems.map { it.eventId }).containsExactly("candle co", "b_candleco")
    }

    @Test
    fun `heterogeneous keeps a recent search and a brand with the same text`() {
        val brand = item(ItemVariant.RECENT_BRAND, "b_candleco")
        val recent = item(ItemVariant.RECENT_SEARCH, "Candle-Co")

        val selection = TypeaheadSelectionPolicy.Heterogeneous.select(
            recents = listOf(),
            brands = listOf(),
            queries = listOf(),
            retrieved = listOf(candidate(brand, "Candle Co"), candidate(recent, "Candle-Co")),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(brand.candidateKey() to 0.9, recent.candidateKey() to 0.5),
        )

        assertThat(selection.mainItems.map { it.eventId }).containsExactly("Candle-Co", "b_candleco")
    }

    @Test
    fun `flattened control concatenates recents, queries, then brands in one list`() {
        val recent = item(ItemVariant.RECENT_SEARCH, "recent")
        val brand = item(ItemVariant.RECENT_BRAND, "b_brand")
        val queryItem = item(ItemVariant.SUGGESTED_SEARCH, "query")

        val selection = TypeaheadSelectionPolicy.FlattenedControl.select(
            recents = listOf(recent),
            brands = listOf(brand),
            queries = listOf(queryItem),
            retrieved = listOf(),
            maxResults = MOBILE_MAX_RESULTS,
            scores = mapOf(),
        )

        with(selection) {
            assertThat(mainItems.map { it.eventId }).containsExactly("recent", "query", "b_brand")
            assertThat(brandItems).isEmpty()
            assertThat(needsRawQueryFallback).isFalse()
        }
    }

    @Test
    fun `flattened control truncates the combined list to maxResults`() {
        // Per-source caps (3 recents, 5 brands) can exceed a tighter maxResults override on their own.
        val recents = (1..3).map { item(ItemVariant.RECENT_SEARCH, "recent$it") }
        val brands = (1..5).map { item(ItemVariant.RECENT_BRAND, "b_brand$it") }

        val selection = TypeaheadSelectionPolicy.FlattenedControl.select(
            recents = recents,
            brands = brands,
            queries = listOf(),
            retrieved = listOf(),
            maxResults = 4,
            scores = mapOf(),
        )

        assertThat(selection.mainItems.map { it.eventId })
            .containsExactly("recent1", "recent2", "recent3", "b_brand1")
    }

    private fun candidate(item: SearchSuggestionItem, text: String): TypeaheadCandidate =
        TypeaheadCandidate.of(item, text)

    private fun item(variant: ItemVariant, eventId: String): SearchSuggestionItem =
        SearchSuggestionItem(variant = variant, eventId = eventId)
}
