package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.localization.DateFormatter
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.GetRecentSearchTermsResponse
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.QuerySuggesterResponse
import com.faire.proto.data.RecentSearchTermWithTimestamp
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.proto.data.SuggestedQuery
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.data_providers.TopBrandCategoryPathIdentifiersProvider
import com.faire.search.QuerySuggestionsClient
import com.faire.search.SearchBrandSuggestionsClient
import com.faire.search.SearchCoreSettings.SHADOW_LOG_SCORE_260526
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_BRAND_CAP
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_QUERY_SUGGESTION_CAP
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_RECENT_SEARCH_CAP
import com.faire.search.SearchCoreSettings.TYPEAHEAD_RECENT_SEARCH_RETRIEVAL_LIMIT
import com.faire.search.SuggestionRankingResult
import com.faire.settings.Settings
import com.faire.suggestions.SuggestionCandidateKey.Companion.candidateKey
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@Suppress("LargeClass")
internal class TypeaheadSearchSuggestionsProducerGraphTest {

    private val querySuggestionsClient = mockk<QuerySuggestionsClient>()
    private val searchBrandSuggestionsClient = mockk<SearchBrandSuggestionsClient>()
    private val wireCache = mockk<WireCache>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val settings = mockk<Settings>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val dateFormatter = mockk<DateFormatter>(relaxed = true)
    private val topBrandCategoryPathIdentifiersProvider = mockk<TopBrandCategoryPathIdentifiersProvider>(relaxed = true)
    private val brandSubtitleBuilder = BrandSubtitleBuilder(stringTranslator, dateFormatter, topBrandCategoryPathIdentifiersProvider, TestClock())
    private val suggestionRankingService = SuggestionRankingService(querySuggestionsClient)
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
        every { getIfInScope() } returns LocaleKey(country = null, language = Language.ENG)
    }

    private val query = "candles"

    private lateinit var recentSearchesProducer: TypeaheadRecentSearchesProducer
    private lateinit var brandSuggestionsProducer: TypeaheadBrandSuggestionsProducer
    private lateinit var displayBrandSuggestionsProducer: TypeaheadDisplayBrandSuggestionsProducer
    private lateinit var querySuggestionsProducer: TypeaheadQuerySuggestionsProducer
    private lateinit var pillsProducer: TypeaheadPillsProducer

    @BeforeEach
    fun setUp() {
        mockkObject(DbBrand.Companion)

        val urlFactory = mockk<UrlFactory>(relaxed = true)
        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory

        recentSearchesProducer = TypeaheadRecentSearchesProducer(querySuggestionsClient, settings)
        brandSuggestionsProducer = TypeaheadBrandSuggestionsProducer(searchBrandSuggestionsClient, wireCache)
        displayBrandSuggestionsProducer = TypeaheadDisplayBrandSuggestionsProducer()
        querySuggestionsProducer = TypeaheadQuerySuggestionsProducer(querySuggestionsClient)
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
        every { settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116) } returns false
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_RECENT_SEARCH_CAP) } returns 5
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_QUERY_SUGGESTION_CAP) } returns 10
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_BRAND_CAP) } returns 5
        every { settings.get(TYPEAHEAD_RECENT_SEARCH_RETRIEVAL_LIMIT) } returns 10
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE) } returns 8
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB) } returns 15
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_MOBILE) } returns 8
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB) } returns 15
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD) } returns 4
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY) } returns 3
        every {
            stringTranslator.get("search_suggestions.primary_category.home_decor")
        } returns "Home Decor"
        every { topBrandCategoryPathIdentifiersProvider.getByBrandToken(any()) } returns null
        every {
            querySuggestionsClient.rankSuggestionCandidates(any(), any(), any(), any(), any())
        } returns SuggestionRankingResult.FAILED
        pillsProducer = TypeaheadPillsProducer(
            urlFactoryBuilderProvider,
            settings,
            brandSubtitleBuilder,
            mockk<RecentSearchSubtitleBuilder>(relaxed = true),
            suggestionRankingService,
            localeKeyProvider,
        )

        setupBrandData(mapOf())
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(DbBrand.Companion)
    }

    @ParameterizedTest(name = "heterogeneous={0}")
    @CsvSource(
        "false", // grouped (split): heterogeneous off
        "true", // unified via TYPEAHEAD_HETEROGENEOUS_RANKING_261116
    )
    fun `groups items based on heterogeneous setting`(heterogeneous: Boolean) {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns heterogeneous
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns heterogeneous

        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()
        val brand3Token = "b_brand3".toToken<BRAND>()

        // Recent searches must prefix-match query "candles"
        setupRecentSearches(listOf("candles scented", "candles large", "candles votives", "candles jar"))
        setupBrandSuggestions(listOf("b_brand1", "b_brand2", "b_brand3", "b_brand4"))
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "Brand Two"),
                brand3Token to createBrand("b_brand3", "Brand Three"),
            ),
        )
        setupQuerySuggestions(listOf("query1", "query2", "query3", "query4"))

        val groups = runProducerChain(Platform.WEB, sessionData = sessionData)

        val isUnified = heterogeneous
        if (isUnified) {
            // SageMaker is stubbed as failed, so unified falls back to control caps in one list:
            // recents, then queries, then brands. No Brands section.
            assertThat(groups.mainItems.map { it.eventId }).containsExactly(
                "candles scented",
                "candles large",
                "candles votives",
                "query1",
                "query2",
                "query3",
                "query4",
                "b_brand1",
                "b_brand2",
                "b_brand3",
            )
            assertThat(groups.brandItems).isEmpty()
        } else {
            // Grouped (split): 3 recent (cap) + 4 queries in mainItems; 3 brands (cap) in brandItems.
            assertThat(groups.mainItems.map { it.eventId }).containsExactly(
                "candles scented",
                "candles large",
                "candles votives",
                "query1",
                "query2",
                "query3",
                "query4",
            )
            assertThat(groups.brandItems.map { it.eventId }).containsExactly(
                "b_brand1",
                "b_brand2",
                "b_brand3",
            )
            assertThat(groups.mainItems.size + groups.brandItems.size).isEqualTo(10)
        }
    }

    private fun createBrand(token: String, name: String): LayoutBrand {
        return LayoutBrand(token = token, name = name)
    }

    @Test
    fun `respects max 3 recent searches in results`() {
        // Recent searches must prefix-match query "candles"
        setupRecentSearches(listOf("candles 1", "candles 2", "candles 3", "candles 4", "candles 5"))
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB)

        assertThat(groups.mainItems).hasSize(3)
        assertThat(groups.mainItems.map { it.eventId }).containsExactly("candles 1", "candles 2", "candles 3")
        assertThat(groups.brandItems).isEmpty()
    }

    @Test
    fun `respects mobile platform limit of 8 results`() {
        // Recent searches must prefix-match query "candles"
        setupRecentSearches(listOf("candles 1", "candles 2", "candles 3"))
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf("query1", "query2", "query3", "query4", "query5", "query6"))

        val groups = runProducerChain(Platform.APP)

        // mobile max = 8, no brands, so 3 recent + 5 queries = 8
        assertThat(groups.mainItems).hasSize(8)
        assertThat(groups.mainItems.map { it.eventId }).containsExactly(
            "candles 1",
            "candles 2",
            "candles 3",
            "query1",
            "query2",
            "query3",
            "query4",
            "query5",
        )
        assertThat(groups.brandItems).isEmpty()
    }

    @Test
    fun `items have correct variants - RECENT_SEARCH, RECENT_BRAND, SUGGESTED_SEARCH`() {
        val brand1Token = "b_brand1".toToken<BRAND>()

        // Recent searches must prefix-match query "candles"
        setupRecentSearches(listOf("candles 1", "candles 2"))
        setupBrandSuggestions(listOf("b_brand1"))
        setupBrandData(mapOf(brand1Token to createBrand("b_brand1", "Brand One")))
        setupQuerySuggestions(listOf("query1", "query2"))

        val groups = runProducerChain(Platform.WEB)

        // Recent searches should have RECENT_SEARCH variant
        val recentSearchItems = groups.mainItems.filter { it.dismissRequest?.dismissSearch != null }
        assertThat(recentSearchItems).hasSize(2)
        assertThat(recentSearchItems).allSatisfy { assertThat(it.variant).isEqualTo(ItemVariant.RECENT_SEARCH) }

        // Brand items should have RECENT_BRAND variant but no dismiss request
        assertThat(groups.brandItems).hasSize(1)
        assertThat(groups.brandItems).allSatisfy { item ->
            assertThat(item.variant).isEqualTo(ItemVariant.RECENT_BRAND)
            assertThat(item.dismissRequest).isNull()
        }

        // Query suggestion items should have SUGGESTED_SEARCH variant and no dismiss request
        val querySuggestionItems = groups.mainItems.filter { it.variant == ItemVariant.SUGGESTED_SEARCH }
        assertThat(querySuggestionItems).hasSize(2)
        assertThat(querySuggestionItems).allSatisfy { assertThat(it.dismissRequest).isNull() }
    }

    @Test
    fun `suggestion text has emphasis on non-matched portion`() {
        // Query "cand" partially matches "scented candle"
        // Expected: "scented " (non-matched, emphasis) + "cand" (matched, plain) + "le" (non-matched, emphasis)
        setupRecentSearches(listOf())
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf("scented candle"))

        val groups = runProducerChain(Platform.WEB, queryOverride = "cand")

        val suggestionText = groups.mainItems.single().text!!
        val segments = suggestionText.slateTextSegments
        assertThat(segments).hasSize(3)
        assertThat(segments[0].content).isEqualTo("scented ")
        assertThat(segments[0].decorators).containsExactly(TextDecorator.EMPHASIS)
        assertThat(segments[1].content).isEqualTo("cand")
        assertThat(segments[1].decorators).isEmpty()
        assertThat(segments[2].content).isEqualTo("le")
        assertThat(segments[2].decorators).containsExactly(TextDecorator.EMPHASIS)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `brand items subtitle presence depends on metadata setting`(settingEnabled: Boolean) {
        val brand1Token = "b_brand1".toToken<BRAND>()

        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns settingEnabled
        setupRecentSearches(listOf("candles scented"))
        setupBrandSuggestions(listOf("b_brand1"))
        setupHomeDecorBrandBasedInLosAngeles(brand1Token)
        setupQuerySuggestions(listOf("query1"))

        val groups = runProducerChain(Platform.WEB, sessionData = mockk<RetailerSessionData>(relaxed = true))

        assertThat(groups.brandItems).hasSize(1)
        val brandItem = groups.brandItems.single()
        if (settingEnabled) {
            assertThat(brandItem.metadata).isNotNull()
            val subtitleSegment = brandItem.metadata!!.subtitle!!.slateTextSegments.single()
            assertThat(subtitleSegment.type).isEqualTo(TextStyleType.LABEL)
            assertThat(subtitleSegment.color).isEqualTo(ColorTokenKey.CORE_TEXT_SECONDARY)
            // Never-ordered brand shows Top C1 + location
            assertThat(subtitleSegment.content).isEqualTo("Home Decor \u00B7 Los Angeles, California")
        } else {
            assertThat(brandItem.metadata).isNull()
        }

        // Non-brand items should never have metadata
        assertThat(groups.mainItems).allSatisfy { assertThat(it.metadata).isNull() }
    }

    @Test
    fun `heterogeneous brand items label the type and drop the based-in location`() {
        val brand1Token = "b_brand1".toToken<BRAND>()

        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every { stringTranslator.get("search_suggestions.subtitle.brand") } returns "Brand"
        setupRecentSearches(listOf())
        setupBrandSuggestions(listOf("b_brand1"))
        setupHomeDecorBrandBasedInLosAngeles(brand1Token)
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB, sessionData = mockk<RetailerSessionData>(relaxed = true))

        val metadata = groups.mainItems.single().metadata!!
        assertThat(metadata.subtitle!!.slateTextSegments.single().content).isEqualTo("Brand \u00B7 Home Decor")
        assertThat(metadata.inlineSubtitleOnDesktop).isTrue()
    }

    @Test
    fun `caps brands at 3 for short queries under brand metadata treatment`() {
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        val brandTokens = listOf("b_brand1", "b_brand2", "b_brand3", "b_brand4")
        setupRecentSearches(listOf())
        setupBrandSuggestions(brandTokens)
        setupBrandData(brandTokens.associate { it.toToken<BRAND>() to createBrand(it, it) })
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB, queryOverride = "can", sessionData = mockk<RetailerSessionData>(relaxed = true))

        assertThat(groups.brandItems).hasSize(3)
    }

    @Test
    fun `does not cap brands at 3 once query reaches the short-query threshold`() {
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        val brandTokens = listOf("b_brand1", "b_brand2", "b_brand3", "b_brand4")
        setupRecentSearches(listOf())
        setupBrandSuggestions(brandTokens)
        setupBrandData(brandTokens.associate { it.toToken<BRAND>() to createBrand(it, it) })
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB, queryOverride = "cand", sessionData = mockk<RetailerSessionData>(relaxed = true))

        assertThat(groups.brandItems).hasSize(4)
    }

    /**
     * Heterogeneous ranking shows subtitles, but that alone must not also apply the short-query
     * brand cap: that cap is specific to the metadata experiments and would otherwise change
     * candidate composition for a cohort not enrolled in them.
     */
    @Test
    fun `does not cap brands at 3 for short queries when only heterogeneous ranking is on`() {
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        val brandTokens = listOf("b_brand1", "b_brand2", "b_brand3", "b_brand4")
        setupRecentSearches(listOf())
        setupBrandSuggestions(brandTokens)
        setupBrandData(brandTokens.associate { it.toToken<BRAND>() to createBrand(it, it) })
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB, queryOverride = "can", sessionData = mockk<RetailerSessionData>(relaxed = true))

        assertThat(groups.mainItems.count { it.variant == ItemVariant.RECENT_BRAND }).isEqualTo(4)
    }

    @Test
    fun `does not cap brands at 3 for short queries when brand metadata treatment is off`() {
        val brandTokens = listOf("b_brand1", "b_brand2", "b_brand3", "b_brand4")
        setupRecentSearches(listOf())
        setupBrandSuggestions(brandTokens)
        setupBrandData(brandTokens.associate { it.toToken<BRAND>() to createBrand(it, it) })
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB, queryOverride = "can", sessionData = mockk<RetailerSessionData>(relaxed = true))

        assertThat(groups.brandItems).hasSize(4)
    }

    @Test
    fun `returns prefix-matched recent searches from server`() {
        // Server returns only prefix-matched results
        setupRecentSearches(listOf("candles scented", "candles large", "candles votives"))
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB)

        // Server-side prefix matching returns only matching results
        assertThat(groups.mainItems).hasSize(3)
        assertThat(groups.mainItems.map { it.eventId }).containsExactly(
            "candles scented",
            "candles large",
            "candles votives",
        )
    }

    @Test
    fun `respects platform max in heterogeneous mode`() {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true

        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()
        val brand3Token = "b_brand3".toToken<BRAND>()

        setupRecentSearches(listOf("candles 1", "candles 2", "candles 3"))
        setupBrandSuggestions(listOf("b_brand1", "b_brand2", "b_brand3"))
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "Brand Two"),
                brand3Token to createBrand("b_brand3", "Brand Three"),
            ),
        )
        setupQuerySuggestions((1..10).map { "query$it" })

        val groups = runProducerChain(Platform.APP, sessionData = sessionData)

        // Scoring failed: control caps flattened. Mobile cap 8 → 3 recents + 2 queries + 3 brands.
        assertThat(groups.mainItems).hasSize(8)
        assertThat(groups.mainItems.map { it.eventId }).containsExactly(
            "candles 1",
            "candles 2",
            "candles 3",
            "query1",
            "query2",
            "b_brand1",
            "b_brand2",
            "b_brand3",
        )
        assertThat(groups.brandItems).isEmpty()
    }

    @Test
    fun `falls back to raw query in heterogeneous mode when no suggestions found`() {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true

        setupRecentSearches(listOf())
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB, sessionData = sessionData)

        assertThat(groups.mainItems).hasSize(1)
        assertThat(groups.mainItems.single().eventId).isEqualTo(query)
        assertThat(groups.brandItems).isEmpty()
    }

    @Test
    fun `does not filter recent search items matching brand names in split mode`() {
        val brand1Token = "b_brand1".toToken<BRAND>()

        setupRecentSearches(listOf("nike", "candles scented"))
        setupBrandSuggestions(listOf("b_brand1"))
        setupBrandData(mapOf(brand1Token to createBrand("b_brand1", "nike")))
        setupQuerySuggestions(listOf("query1"))

        val groups = runProducerChain(Platform.WEB, sessionData = mockk<RetailerSessionData>(relaxed = true))

        val recentSearchEventIds = groups.mainItems
            .filter { it.variant == ItemVariant.RECENT_SEARCH }
            .map { it.eventId }
        assertThat(recentSearchEventIds).containsExactly("nike", "candles scented")
        assertThat(groups.brandItems.map { it.eventId }).containsExactly("b_brand1")
    }

    @Test
    fun `falls back to raw query as suggestion when no suggestions found`() {
        setupRecentSearches(listOf())
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB)

        assertThat(groups.mainItems).hasSize(1)
        assertThat(groups.brandItems).isEmpty()
        val fallbackItem = groups.mainItems.single()
        assertThat(fallbackItem.variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
        assertThat(fallbackItem.eventId).isEqualTo(query)
    }

    @Test
    fun `does not add raw query fallback when suggestions exist`() {
        setupRecentSearches(listOf("candles scented"))
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB)

        assertThat(groups.mainItems).hasSize(1)
        assertThat(groups.mainItems.single().eventId).isEqualTo("candles scented")
        assertThat(groups.mainItems.single().variant).isEqualTo(ItemVariant.RECENT_SEARCH)
    }

    @Test
    fun `showR2BBanner is true when total suggestions below threshold`() {
        setupRecentSearches(listOf("candles 1"))
        setupBrandSuggestions(listOf())
        setupQuerySuggestions(listOf("query1", "query2"))

        val groups = runProducerChain(Platform.WEB)

        // 1 recent + 2 queries + 0 brands = 3 total, which is < 5
        assertThat(groups.mainItems.size + groups.brandItems.size).isEqualTo(3)
        assertThat(groups.showR2BBanner).isTrue()
    }

    @Test
    fun `showR2BBanner is false when total suggestions at or above threshold`() {
        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()

        setupRecentSearches(listOf("candles 1", "candles 2"))
        setupBrandSuggestions(listOf("b_brand1", "b_brand2"))
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "Brand Two"),
            ),
        )
        setupQuerySuggestions(listOf("query1", "query2", "query3"))

        val groups = runProducerChain(Platform.WEB)

        // 2 recent + 3 queries + 2 brands = 7 total, which is >= 5
        assertThat(groups.mainItems.size + groups.brandItems.size).isEqualTo(7)
        assertThat(groups.showR2BBanner).isFalse()
    }

    @Test
    fun `showR2BBanner is false when total suggestions exactly at threshold`() {
        val brand1Token = "b_brand1".toToken<BRAND>()

        setupRecentSearches(listOf("candles 1", "candles 2"))
        setupBrandSuggestions(listOf("b_brand1"))
        setupBrandData(mapOf(brand1Token to createBrand("b_brand1", "Brand One")))
        setupQuerySuggestions(listOf("query1", "query2"))

        val groups = runProducerChain(Platform.WEB)

        // 2 recent + 2 queries + 1 brand = 5 total, which is == 5 (not < 5)
        assertThat(groups.mainItems.size + groups.brandItems.size).isEqualTo(5)
        assertThat(groups.showR2BBanner).isFalse()
    }

    @Test
    fun `heterogeneous mode populates rankerScores on returned groups`() {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true

        val brand1Token = "b_brand1".toToken<BRAND>()

        setupRecentSearches(listOf("candles 1"))
        setupBrandSuggestions(listOf("b_brand1"))
        setupBrandData(mapOf(brand1Token to createBrand("b_brand1", "Brand One")))
        setupQuerySuggestions(listOf("query1"))

        every {
            querySuggestionsClient.rankSuggestionCandidates(any(), any(), any(), any(), any())
        } answers {
            val items = firstArg<List<SearchSuggestionItem>>()
            SuggestionRankingResult.success(
                items.associate { item ->
                    item.candidateKey() to when (item.eventId) {
                        "candles 1" -> 0.5
                        "b_brand1" -> 0.9
                        "query1" -> 0.1
                        else -> 0.0
                    }
                },
            )
        }

        val groups = runProducerChain(Platform.WEB, sessionData = sessionData)

        val rankerScoresByEventId = groups.rankerScores.mapKeys { (item, _) -> item.eventId }
        assertThat(rankerScoresByEventId).containsOnly(
            entry("candles 1", 0.5),
            entry("b_brand1", 0.9),
            entry("query1", 0.1),
        )
    }

    @Test
    fun `split mode with shadow toggle populates rankerScores but keeps split ordering`() {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526)
        } returns true

        val brand1Token = "b_brand1".toToken<BRAND>()

        setupRecentSearches(listOf("candles 1"))
        setupBrandSuggestions(listOf("b_brand1"))
        setupBrandData(mapOf(brand1Token to createBrand("b_brand1", "Brand One")))
        setupQuerySuggestions(listOf("query1"))

        every {
            querySuggestionsClient.rankSuggestionCandidates(any(), any(), any(), any(), any())
        } answers {
            val items = firstArg<List<SearchSuggestionItem>>()
            SuggestionRankingResult.success(
                items.associate { item ->
                    item.candidateKey() to when (item.eventId) {
                        "candles 1" -> 0.5
                        "b_brand1" -> 0.9
                        "query1" -> 0.1
                        else -> 0.0
                    }
                },
            )
        }

        val groups = runProducerChain(Platform.WEB, sessionData = sessionData)

        val rankerScoresByEventId = groups.rankerScores.mapKeys { (item, _) -> item.eventId }
        assertThat(rankerScoresByEventId).containsOnly(
            entry("candles 1", 0.5),
            entry("b_brand1", 0.9),
            entry("query1", 0.1),
        )
        // User-facing layout is unchanged: split-mode places recent + queries in mainItems and
        // brands stay in brandItems, regardless of the shadow scores.
        assertThat(groups.mainItems.map { it.eventId }).containsExactly("candles 1", "query1")
        assertThat(groups.brandItems.map { it.eventId }).containsExactly("b_brand1")
    }

    @Test
    fun `split mode with shadow toggle does not call ranker on empty candidates`() {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526)
        } returns true
        // Override the setUp default: fail if the producer reaches the ranker on empty candidates.
        every {
            querySuggestionsClient.rankSuggestionCandidates(any(), any(), any(), any(), any())
        } answers {
            error("rankSuggestionCandidates should not be called when candidates is empty")
        }

        setupRecentSearches(listOf())
        setupBrandSuggestions(listOf())
        setupBrandData(mapOf())
        setupQuerySuggestions(listOf())

        val groups = runProducerChain(Platform.WEB, sessionData = sessionData)

        assertThat(groups.rankerScores).isEmpty()
    }

    @Test
    fun `heterogeneous ranking uses lowercase brand names`() {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true

        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()

        setupRecentSearches(listOf())
        setupBrandSuggestions(listOf("b_brand1", "b_brand2"))
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "BRAND TWO"),
            ),
        )
        setupQuerySuggestions(listOf())

        every {
            querySuggestionsClient.rankSuggestionCandidates(any(), any(), any(), any(), any())
        } answers {
            val items = firstArg<List<SearchSuggestionItem>>()
            val brandTexts = items
                .filter { it.variant == ItemVariant.RECENT_BRAND }
                .associate { item ->
                    item.eventId to item.text?.slateTextSegments
                        ?.joinToString("") { it.content.orEmpty() }
                        ?.lowercase()
                        ?.replace('-', ' ')
                }
            assertThat(brandTexts).containsEntry("b_brand1", "brand one")
            assertThat(brandTexts).containsEntry("b_brand2", "brand two")
            SuggestionRankingResult.success(
                items.associate { item ->
                    item.candidateKey() to when (item.eventId) {
                        "b_brand2" -> 0.9
                        "b_brand1" -> 0.1
                        else -> 0.0
                    }
                },
            )
        }

        val groups = runProducerChain(Platform.WEB, sessionData = sessionData)

        assertThat(groups.mainItems.map { it.eventId }).containsExactly("b_brand2", "b_brand1")
    }

    private fun runProducerChain(
        platform: Platform,
        queryOverride: String = query,
        sessionData: SessionData? = null,
    ): TypeaheadSuggestionGroups {
        val recentSearches = recentSearchesProducer.produce(queryOverride)
        val brandSuggestions = brandSuggestionsProducer.produce(queryOverride)
        val brands = displayBrandSuggestionsProducer.produce(brandSuggestions)
        val querySuggestions = querySuggestionsProducer.produce(queryOverride)

        return pillsProducer.produce(
            sessionData = sessionData,
            query = queryOverride,
            platform = platform,
            requestId = "test-request-id",
            recentSearches = recentSearches,
            brandSuggestions = brandSuggestions,
            brands = brands,
            querySuggestions = querySuggestions,
            newProductsCounts = BrandNewProductsCounts(mapOf()),
            brandLastOrderDates = BrandLastOrderDates(mapOf()),
            brandCartEngagement = BrandCartEngagement(setOf()),
        )
    }

    private fun setupHomeDecorBrandBasedInLosAngeles(brandToken: Token<BRAND>) {
        setupBrandData(
            mapOf(
                brandToken to createBrand(brandToken.id, "Brand One").copy(
                    primaryCategory = Brand.PrimaryCategory.HOME_DECOR,
                    basedInCity = "Los Angeles",
                    basedInState = "CA",
                    basedInCountry = "US",
                ),
            ),
        )
    }

    private fun setupRecentSearches(searches: List<String>) {
        every { querySuggestionsClient.getRetailerRecentSearchTerms(any()) } returns
            GetRecentSearchTermsResponse(
                recentSearchTerms = searches,
                recentSearchTermsWithTimestamps = searches.mapIndexed { index, term ->
                    RecentSearchTermWithTimestamp(
                        searchTerm = term,
                        lastPerformedAtMillis = (searches.size - index).toLong(),
                    )
                },
            )
    }

    private fun setupBrandSuggestions(brandTokens: List<String>) {
        every { searchBrandSuggestionsClient.fetchBrandSuggestions(any(), any()) } returns brandTokens
    }

    private fun setupQuerySuggestions(queries: List<String>) {
        every { querySuggestionsClient.getQuerySuggestions(any()) } returns
            QuerySuggesterResponse(suggestedQueries = queries.map { SuggestedQuery(suggestion = it) })
    }

    private fun setupBrandData(brands: Map<Token<BRAND>, LayoutBrand>) {
        every { wireCache.getBrandsByTokens(any<Collection<Token<BRAND>>>()) } returns brands
    }
}
