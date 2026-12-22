package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSearchSuggestionSettings.MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutBrand
import com.faire.search.SearchCoreSettings.SHADOW_LOG_SCORE_260526
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_BRAND_CAP
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_QUERY_SUGGESTION_CAP
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_RECENT_SEARCH_CAP
import com.faire.search.SuggestionRankingResult
import com.faire.settings.Settings
import com.faire.suggestions.SuggestionCandidateKey
import com.faire.suggestions.SuggestionCandidateKey.Companion.candidateKey
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val QUERY = "candles"
private const val MOBILE_MAX_RESULTS = 13
private const val WEB_MAX_RESULTS = 15
private const val HETERO_MOBILE_MAX_RESULTS = 12
private const val HETERO_WEB_MAX_RESULTS = 12

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class TypeaheadPillsProducerCapsTest {

    private val settings = mockk<Settings>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val brandSubtitleBuilder = mockk<BrandSubtitleBuilder>(relaxed = true)
    private val suggestionRankingService = mockk<SuggestionRankingService>(relaxed = true)
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
        every { getIfInScope() } returns LocaleKey(country = null, language = Language.ENG)
    }
    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    private lateinit var producer: TypeaheadPillsProducer

    @BeforeEach
    fun setUp() {
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory

        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE) } returns MOBILE_MAX_RESULTS
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB) } returns WEB_MAX_RESULTS
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE) } returns HETERO_MOBILE_MAX_RESULTS
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB) } returns HETERO_WEB_MAX_RESULTS
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD) } returns 0
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526)
        } returns false
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_RECENT_SEARCH_CAP) } returns 5
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_QUERY_SUGGESTION_CAP) } returns 10
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_BRAND_CAP) } returns 5
        every { settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116) } returns false
        stubIndependentBrandCap(independentBrandCap = true)

        producer = TypeaheadPillsProducer(
            urlFactoryBuilderProvider,
            settings,
            brandSubtitleBuilder,
            mockk<RecentSearchSubtitleBuilder>(relaxed = true),
            suggestionRankingService,
            localeKeyProvider,
        )
    }

    @Test
    fun `caps recent and query suggestions at 6 while brands keep their own cap`() {
        val groups = produce(recentSearchCount = 3, querySuggestionCount = 6, brandCount = 6)

        assertThat(groups.mainItems.map { it.eventId }).isEqualTo(expected(recent = 3, queries = 3))
        assertThat(groups.brandItems.map { it.eventId })
            .isEqualTo((1..5).map { "b_brand$it" })
    }

    @Test
    fun `fills the combined cap with query suggestions when there are fewer recent searches`() {
        val groups = produce(recentSearchCount = 1, querySuggestionCount = 8, brandCount = 6)

        assertThat(groups.mainItems.map { it.eventId }).isEqualTo(expected(recent = 1, queries = 5))
    }

    @Test
    fun `heterogeneous mode keeps the shared budget since brands merge into the main list`() {
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } answers {
            SuggestionRankingResult.success(
                firstArg<List<SearchSuggestionItem>>().associate { it.candidateKey() to 0.5 },
            )
        }

        val groups = produce(recentSearchCount = 3, querySuggestionCount = 6, brandCount = 6)

        // Equal scores keep retrieval order: 3 recents + 6 brands + 3 of 6 queries in the mobile
        // top-12. The brand ceiling then drops the 6th brand; that slot is not backfilled.
        assertThat(groups.mainItems).hasSize(11)
        assertThat(groups.brandItems).isEmpty()
    }

    @Test
    fun `heterogeneous mode flattens control caps when ranking fails`() {
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } returns
            SuggestionRankingResult.FAILED

        val groups = produce(recentSearchCount = 3, querySuggestionCount = 6, brandCount = 6)

        // Hetero skips the independent brand cap, so query slots use the shared budget:
        // 12 − 3 recents − 5 brands = 4 queries, then brands appended. No Brands header.
        assertThat(groups.mainItems.map { it.eventId })
            .isEqualTo(expected(recent = 3, queries = 4) + (1..5).map { "b_brand$it" })
        assertThat(groups.brandItems).isEmpty()
        assertThat(groups.rankerScores).isEmpty()
    }

    @Test
    fun `heterogeneous mode keeps a query matching a brand name and omits brand dedupe keys`() {
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        lateinit var dedupeKeys: Map<SuggestionCandidateKey, String>
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } answers {
            dedupeKeys = arg(4)
            SuggestionRankingResult.success(
                firstArg<List<SearchSuggestionItem>>().associate { it.candidateKey() to 0.5 },
            )
        }

        val groups = produce(
            recentSearchCount = 0,
            querySuggestionCount = 0,
            brandCount = 1,
            querySuggestions = listOf("brand 1", "query1"),
        )

        assertThat(groups.mainItems.map { it.eventId }).containsExactlyInAnyOrder("b_brand1", "brand 1", "query1")
        assertThat(dedupeKeys.keys.map { it.variant }).doesNotContain(SearchSuggestionItem.ItemVariant.RECENT_BRAND)
    }

    @Test
    fun `shadow-logged control mode keeps brand dedupe keys in the ranker request`() {
        every {
            settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526)
        } returns true
        lateinit var dedupeKeys: Map<SuggestionCandidateKey, String>
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } answers {
            dedupeKeys = arg(4)
            SuggestionRankingResult.success(
                firstArg<List<SearchSuggestionItem>>().associate { it.candidateKey() to 0.5 },
            )
        }

        produce(recentSearchCount = 0, querySuggestionCount = 1, brandCount = 1)

        assertThat(dedupeKeys.keys.map { it.variant }).contains(SearchSuggestionItem.ItemVariant.RECENT_BRAND)
    }

    // Brands keep eating the shared budget on every path that does not compose the new cap.
    @ParameterizedTest(name = "ungated by {0}")
    @ValueSource(strings = ["TOGGLE_OFF", "WEB", "LOGGED_OUT"])
    fun `brands keep consuming the shared budget on every ungated path`(ungatedBy: String) {
        val isWeb = ungatedBy == "WEB"
        stubIndependentBrandCap(independentBrandCap = ungatedBy != "TOGGLE_OFF")

        val groups = produce(
            recentSearchCount = 3,
            querySuggestionCount = 8,
            brandCount = 6,
            platform = if (isWeb) Platform.WEB else Platform.APP,
            retailerSessionData = if (ungatedBy == "LOGGED_OUT") null else sessionData,
        )

        // maxResults - 5 brands - 3 recent leaves 5 query slots on mobile and 7 on web.
        assertThat(groups.mainItems.map { it.eventId })
            .isEqualTo(expected(recent = 3, queries = if (isWeb) 7 else 5))
        assertThat(groups.brandItems).hasSize(5)
    }

    @Test
    fun `ranks all retrieved brands while keeping the display cap`() {
        every {
            settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526)
        } returns true
        val displayedBrandCount = 5
        val retrievedBrandCount = 7
        val allBrandIds = (1..retrievedBrandCount).map { "b_brand$it" }
        lateinit var rankedEventIds: List<String?>
        every {
            suggestionRankingService.rankCandidates(any(), any(), any(), any(), any())
        } answers {
            val items = firstArg<List<SearchSuggestionItem>>()
            rankedEventIds = items.map { it.eventId }
            SuggestionRankingResult.success(items.associate { it.candidateKey() to 0.5 })
        }

        val groups = produce(
            recentSearchCount = 0,
            querySuggestionCount = 0,
            brandCount = displayedBrandCount,
            retrievedBrandCount = retrievedBrandCount,
            platform = Platform.WEB,
        )

        assertThat(rankedEventIds).containsExactlyElementsOf(allBrandIds)
        assertThat(groups.brandItems.map { it.eventId })
            .containsExactlyElementsOf(allBrandIds.take(displayedBrandCount))
        assertThat(groups.rankerScores.keys.map { it.eventId })
            .containsAll(allBrandIds.drop(displayedBrandCount))
    }

    @Test
    fun `metadata is fetched for the retrieved pool, not just the display set`() {
        val displayed = "b_displayed".toToken<BRAND>()
        val beyondCap = "b_beyondcap".toToken<BRAND>()

        // Both metadata fetchers read this, so a brand winning from the pool has a last-order date
        // and new-product count to build its subtitle from.
        val metadataBrands = TypeaheadMetadataBrandSuggestionsProducer().produce(
            TypeaheadBrandSuggestions(
                displayBrands = mapOf(displayed to LayoutBrand(token = displayed.id)),
                retrievedBrands = mapOf(
                    displayed to LayoutBrand(token = displayed.id),
                    beyondCap to LayoutBrand(token = beyondCap.id),
                ),
            ),
        )

        assertThat(metadataBrands.keys).containsExactly(displayed, beyondCap)
    }

    @Test
    fun `ranks overflow retrieved queries without changing display membership`() {
        every {
            settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526)
        } returns true
        // One recent and one brand leave three of six queries as overflow.
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB) } returns 5
        val allQueryIds = (1..6).map { "query$it" }
        lateinit var rankedEventIds: List<String?>
        every {
            suggestionRankingService.rankCandidates(any(), any(), any(), any(), any())
        } answers {
            val items = firstArg<List<SearchSuggestionItem>>()
            rankedEventIds = items.map { it.eventId }
            SuggestionRankingResult.success(items.associate { it.candidateKey() to 0.5 })
        }

        val groups = produce(
            recentSearchCount = 1,
            querySuggestionCount = 6,
            brandCount = 1,
            platform = Platform.WEB,
        )

        assertThat(rankedEventIds).containsExactly(
            "recent1",
            "b_brand1",
            *allQueryIds.toTypedArray(),
        )
        assertThat(groups.mainItems.map { it.eventId })
            .containsExactly("recent1", "query1", "query2", "query3")
        assertThat(groups.brandItems.map { it.eventId }).containsExactly("b_brand1")
        assertThat(groups.rankerScores.keys.map { it.eventId }).contains("query4", "query5", "query6")
    }

    @Test
    fun `caps displayed queries at 8 while ranking all retrieved queries`() {
        every {
            settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526)
        } returns true
        val allQueryIds = (1..15).map { "query$it" }
        lateinit var rankedEventIds: List<String?>
        every {
            suggestionRankingService.rankCandidates(any(), any(), any(), any(), any())
        } answers {
            val items = firstArg<List<SearchSuggestionItem>>()
            rankedEventIds = items.map { it.eventId }
            SuggestionRankingResult.success(items.associate { it.candidateKey() to 0.5 })
        }

        val groups = produce(
            recentSearchCount = 0,
            querySuggestionCount = 15,
            brandCount = 0,
            platform = Platform.WEB,
        )

        assertThat(rankedEventIds).containsExactlyElementsOf(allQueryIds)
        assertThat(groups.mainItems.map { it.eventId })
            .containsExactlyElementsOf(allQueryIds.take(8))
        assertThat(groups.rankerScores.keys.map { it.eventId })
            .containsAll(allQueryIds.drop(8))
    }

    private fun expected(recent: Int, queries: Int): List<String> =
        (1..recent).map { "recent$it" } + (1..queries).map { "query$it" }

    private fun stubIndependentBrandCap(independentBrandCap: Boolean) {
        every {
            settings.get(any<RetailerSessionData>(), MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812)
        } returns independentBrandCap
    }

    private fun produce(
        recentSearchCount: Int,
        querySuggestionCount: Int,
        brandCount: Int,
        retrievedBrandCount: Int = brandCount,
        platform: Platform = Platform.APP,
        retailerSessionData: RetailerSessionData? = sessionData,
        querySuggestions: List<String> = (1..querySuggestionCount).map { "query$it" },
    ): TypeaheadSuggestionGroups {
        val retrievedBrands: Map<Token<BRAND>, LayoutBrand> = (1..retrievedBrandCount).associate {
            "b_brand$it".toToken<BRAND>() to LayoutBrand(token = "b_brand$it", name = "Brand $it")
        }
        val brands = retrievedBrands.entries.take(brandCount).associate { it.key to it.value }

        return producer.produce(
            sessionData = retailerSessionData,
            query = QUERY,
            platform = platform,
            requestId = "test-request-id",
            recentSearches = (1..recentSearchCount).map {
                RecentSearchWithTimestamp(searchTerm = "recent$it", timestampMillis = it.toLong())
            }.let {
                TypeaheadRecentSearchesResult(displayRecentSearches = it, retrievedRecentSearches = it)
            },
            brandSuggestions = TypeaheadBrandSuggestions(
                displayBrands = brands,
                retrievedBrands = retrievedBrands,
            ),
            brands = brands,
            querySuggestions = querySuggestions,
            newProductsCounts = BrandNewProductsCounts(mapOf()),
            brandLastOrderDates = BrandLastOrderDates(mapOf()),
            brandCartEngagement = BrandCartEngagement(setOf()),
        )
    }
}
