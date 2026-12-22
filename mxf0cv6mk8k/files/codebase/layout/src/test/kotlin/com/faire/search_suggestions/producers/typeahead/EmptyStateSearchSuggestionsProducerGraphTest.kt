package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.TestClock
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.RetailerBrandVisitQueries
import com.faire.localization.DateFormatter
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.GetRecentSearchTermsResponse
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.RecentSearchTermWithTimestamp
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.data_providers.TopBrandCategoryPathIdentifiersProvider
import com.faire.search.QuerySuggestionsClient
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/**
 * Tests for [EmptyStateSearchSuggestionsProducerGraph].
 */
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class EmptyStateSearchSuggestionsProducerGraphTest {

    private val querySuggestionsClient = mockk<QuerySuggestionsClient>()
    private val transactor = mockk<Transactor>()
    private val wireCache = mockk<WireCache>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val settings = mockk<Settings>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val dateFormatter = mockk<DateFormatter>(relaxed = true)
    private val topBrandCategoryPathIdentifiersProvider = mockk<TopBrandCategoryPathIdentifiersProvider>(relaxed = true)
    private val brandSubtitleBuilder = BrandSubtitleBuilder(stringTranslator, dateFormatter, topBrandCategoryPathIdentifiersProvider, TestClock())

    private val retailerToken = "r_test_retailer".toToken<RETAILER>()
    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    private lateinit var recentSearchesProducer: EmptyStateRecentSearchesProducer
    private lateinit var brandVisitsProducer: EmptyStateBrandVisitsProducer
    private lateinit var pillsProducer: EmptyStatePillsProducer

    @BeforeEach
    fun setUp() {
        mockkObject(DbBrand.Companion)
        mockkObject(RetailerBrandVisitQueries)

        val urlFactory = mockk<UrlFactory>(relaxed = true)
        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory

        every { settings.get(SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_MOBILE) } returns 8
        every { settings.get(SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB) } returns 10
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
        recentSearchesProducer = EmptyStateRecentSearchesProducer(querySuggestionsClient)
        brandVisitsProducer = EmptyStateBrandVisitsProducer(transactor, wireCache)
        pillsProducer = EmptyStatePillsProducer(urlFactoryBuilderProvider, settings, brandSubtitleBuilder)

        setupRecentSearchesWithTimestamps(listOf())
        setupBrandVisitsWithTimestamps(mapOf())
        setupBrandData(mapOf())
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(DbBrand.Companion)
        unmockkObject(RetailerBrandVisitQueries)
    }

    @Test
    fun `merges searches and brands into a single recency-sorted list`() {
        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()

        setupRecentSearchesWithTimestamps(
            listOf(
                "search1" to 5000L,
                "search2" to 3000L,
                "search3" to 1000L,
            ),
        )
        setupBrandVisitsWithTimestamps(
            mapOf(
                brand1Token to DateTime(4000),
                brand2Token to DateTime(2000),
            ),
        )
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "Brand Two"),
            ),
        )

        val result = runProducerChain(Platform.WEB)

        // Single consolidated list: searches and brands interleaved by timestamp desc.
        assertThat(result.mainItems.map { it.eventId }).containsExactly(
            "search1",
            "b_brand1",
            "search2",
            "b_brand2",
            "search3",
        )
    }

    @Test
    fun `promotes brands into the first slots even when recent searches fill maxResults`() {
        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()

        // Ten recent searches, all newer than the brand visits, are enough to fill the WEB cap (10).
        setupRecentSearchesWithTimestamps((1..10).map { "search$it" to (20000L - it * 1000) })
        setupBrandVisitsWithTimestamps(
            mapOf(
                brand1Token to DateTime(500),
                brand2Token to DateTime(400),
            ),
        )
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "Brand Two"),
            ),
        )

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).hasSize(10)
        assertThat(result.mainItems.map { it.eventId }).contains("b_brand1", "b_brand2")
        val brandsInFirstSlots = result.mainItems
            .take(EmptyStatePillsProducer.FIRST_SLOTS_COUNT)
            .count { it.variant == ItemVariant.RECENT_BRAND }
        assertThat(brandsInFirstSlots).isGreaterThanOrEqualTo(EmptyStatePillsProducer.MIN_BRANDS_IN_FIRST_SLOTS)
    }

    @Test
    fun `promotes brands within the result window when maxResults is below the first-slots window`() {
        // Override segment: fewer results than FIRST_SLOTS_COUNT (8).
        every { settings.get(SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB) } returns 4

        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()

        // Four recent searches, all newer than the brand visits, fill the reduced cap (4).
        setupRecentSearchesWithTimestamps(
            listOf(
                "search1" to 5000L,
                "search2" to 4000L,
                "search3" to 3000L,
                "search4" to 2000L,
            ),
        )
        setupBrandVisitsWithTimestamps(
            mapOf(
                brand1Token to DateTime(500),
                brand2Token to DateTime(400),
            ),
        )
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "Brand Two"),
            ),
        )

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).hasSize(4)
        assertThat(result.mainItems.map { it.eventId }).contains("b_brand1", "b_brand2")
    }

    @Test
    fun `creates brand items with correct dismiss request`() {
        val brandToken = "b_brand1".toToken<BRAND>()

        setupRecentSearchesWithTimestamps(
            listOf(
                "search1" to 5000L,
                "search2" to 4000L,
                "search3" to 3000L,
                "search4" to 2000L,
            ),
        )
        setupBrandVisitsWithTimestamps(mapOf(brandToken to DateTime(1000)))
        setupBrandData(mapOf(brandToken to createBrand("b_brand1", "Brand One")))

        val result = runProducerChain(Platform.WEB)

        val brandItem = result.mainItems.single { it.variant == ItemVariant.RECENT_BRAND }
        assertThat(brandItem.dismissRequest?.dismissBrand?.brandToken).isEqualTo("b_brand1")
    }

    @Test
    fun `creates recent search items with correct dismiss request`() {
        setupRecentSearchesWithTimestamps(
            listOf(
                "candles" to 5000L,
                "search2" to 4000L,
                "search3" to 3000L,
                "search4" to 2000L,
                "search5" to 1000L,
            ),
        )

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).hasSize(5)
        assertThat(result.mainItems[0].dismissRequest?.dismissSearch?.query).isEqualTo("candles")
    }

    @Test
    fun `respects mobile platform limit of 8 results`() {
        setupRecentSearchesWithTimestamps(
            listOf(
                "search1" to 10000L,
                "search2" to 9000L,
                "search3" to 8000L,
                "search4" to 7000L,
                "search5" to 6000L,
                "search6" to 5000L,
                "search7" to 4000L,
                "search8" to 3000L,
                "search9" to 2000L,
            ),
        )

        val result = runProducerChain(Platform.APP)

        assertThat(result.mainItems.size).isLessThanOrEqualTo(8)
    }

    @Test
    fun `respects web platform limit of 10 results`() {
        setupRecentSearchesWithTimestamps(
            (1..20).map { "search$it" to (20000L - it * 1000) },
        )

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems.size).isLessThanOrEqualTo(10)
    }

    @Test
    fun `handles empty results gracefully`() {
        setupRecentSearchesWithTimestamps(listOf())
        setupBrandVisitsWithTimestamps(mapOf())

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).isEmpty()
    }

    @Test
    fun `returns only brands when no recent searches`() {
        val brand1Token = "b_brand1".toToken<BRAND>()
        val brand2Token = "b_brand2".toToken<BRAND>()
        val brand3Token = "b_brand3".toToken<BRAND>()
        val brand4Token = "b_brand4".toToken<BRAND>()
        val brand5Token = "b_brand5".toToken<BRAND>()

        setupRecentSearchesWithTimestamps(listOf())
        setupBrandVisitsWithTimestamps(
            mapOf(
                brand1Token to DateTime(5000),
                brand2Token to DateTime(4000),
                brand3Token to DateTime(3000),
                brand4Token to DateTime(2000),
                brand5Token to DateTime(1000),
            ),
        )
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One"),
                brand2Token to createBrand("b_brand2", "Brand Two"),
                brand3Token to createBrand("b_brand3", "Brand Three"),
                brand4Token to createBrand("b_brand4", "Brand Four"),
                brand5Token to createBrand("b_brand5", "Brand Five"),
            ),
        )

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).hasSize(5)
        assertThat(result.mainItems).allSatisfy { assertThat(it.variant).isEqualTo(ItemVariant.RECENT_BRAND) }
    }

    @Test
    fun `filters out inactive brands from suggestions`() {
        val activeBrandToken = "b_active".toToken<BRAND>()
        val inactiveBrandToken = "b_inactive".toToken<BRAND>()

        setupRecentSearchesWithTimestamps(listOf())
        setupBrandVisitsWithTimestamps(
            mapOf(
                activeBrandToken to DateTime(5000),
                inactiveBrandToken to DateTime(4000),
            ),
        )
        setupBrandData(
            mapOf(
                activeBrandToken to createBrand("b_active", "Active Brand", active = true),
                inactiveBrandToken to createBrand("b_inactive", "Inactive Brand", active = false),
            ),
        )

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).hasSize(1)
        assertThat(result.mainItems.single().eventId).isEqualTo("b_active")
    }

    @Test
    fun `backfills active brands when inactive brands are filtered out`() {
        val brandTokens = (1..7).map { "b_brand$it".toToken<BRAND>() }

        setupRecentSearchesWithTimestamps(listOf())
        setupBrandVisitsWithTimestamps(
            brandTokens.mapIndexed { index, token -> token to DateTime((7000 - index * 1000).toLong()) }.toMap(),
        )
        setupBrandData(
            mapOf(
                brandTokens[0] to createBrand("b_brand1", "Brand 1", active = true),
                brandTokens[1] to createBrand("b_brand2", "Brand 2", active = false),
                brandTokens[2] to createBrand("b_brand3", "Brand 3", active = false),
                brandTokens[3] to createBrand("b_brand4", "Brand 4", active = true),
                brandTokens[4] to createBrand("b_brand5", "Brand 5", active = true),
                brandTokens[5] to createBrand("b_brand6", "Brand 6", active = true),
                brandTokens[6] to createBrand("b_brand7", "Brand 7", active = true),
            ),
        )

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).hasSize(5)
        assertThat(result.mainItems.map { it.eventId }).containsExactly(
            "b_brand1",
            "b_brand4",
            "b_brand5",
            "b_brand6",
            "b_brand7",
        )
    }

    @Test
    fun `returns only recent searches when no brands`() {
        setupRecentSearchesWithTimestamps(
            listOf(
                "search1" to 5000L,
                "search2" to 4000L,
                "search3" to 3000L,
                "search4" to 2000L,
                "search5" to 1000L,
            ),
        )
        setupBrandVisitsWithTimestamps(mapOf())

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems).hasSize(5)
        assertThat(result.mainItems.map { it.eventId }).containsExactly(
            "search1",
            "search2",
            "search3",
            "search4",
            "search5",
        )
    }

    @Test
    fun `items have correct variants - RECENT_SEARCH and RECENT_BRAND`() {
        val brandToken = "b_brand1".toToken<BRAND>()

        setupRecentSearchesWithTimestamps(
            listOf(
                "search1" to 3000L,
                "search2" to 2000L,
                "search3" to 1000L,
                "search4" to 500L,
                "search5" to 100L,
            ),
        )
        setupBrandVisitsWithTimestamps(mapOf(brandToken to DateTime(4000)))
        setupBrandData(mapOf(brandToken to createBrand("b_brand1", "Brand One")))

        val result = runProducerChain(Platform.WEB)

        assertThat(result.mainItems.filter { it.variant == ItemVariant.RECENT_BRAND }).hasSize(1)
        assertThat(result.mainItems.filter { it.variant == ItemVariant.RECENT_SEARCH }).hasSize(5)
    }

    @ParameterizedTest
    @CsvSource(
        "false, false, false",
        "true, false, true",
        "false, true, true",
        "true, true, true",
    )
    fun `brand items have a metadata subtitle when the metadata setting or heterogeneous ranking is on`(
        metadataOnly: Boolean,
        heterogeneous: Boolean,
        expectMetadata: Boolean,
    ) {
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns metadataOnly
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns heterogeneous
        val brand1Token = "b_brand1".toToken<BRAND>()

        setupRecentSearchesWithTimestamps(listOf("search1" to 2000L))
        setupBrandVisitsWithTimestamps(mapOf(brand1Token to DateTime(3000)))
        setupBrandData(
            mapOf(
                brand1Token to createBrand("b_brand1", "Brand One").copy(
                    primaryCategory = Brand.PrimaryCategory.HOME_DECOR,
                    basedInCity = "Los Angeles",
                    basedInState = "CA",
                    basedInCountry = "US",
                ),
            ),
        )

        val result = runProducerChain(Platform.WEB)

        val brandItem = result.mainItems.single { it.variant == ItemVariant.RECENT_BRAND }
        if (expectMetadata) {
            assertThat(brandItem.metadata).isNotNull()
            // Heterogeneous format: labels the brand type the missing "Brands" header would have.
            assertThat(brandItem.metadata!!.inlineSubtitleOnDesktop).isTrue()
            val subtitleSegment = brandItem.metadata!!.subtitle!!.slateTextSegments.single()
            assertThat(subtitleSegment.type).isEqualTo(TextStyleType.LABEL)
            assertThat(subtitleSegment.color).isEqualTo(ColorTokenKey.CORE_TEXT_SECONDARY)
        } else {
            assertThat(brandItem.metadata).isNull()
        }

        // Recent search items should never have metadata
        val searchItems = result.mainItems.filter { it.variant == ItemVariant.RECENT_SEARCH }
        assertThat(searchItems).allSatisfy { assertThat(it.metadata).isNull() }
    }

    private fun createBrand(token: String, name: String, active: Boolean = true): LayoutBrand {
        return LayoutBrand(token = token, name = name, active = active)
    }

    private fun runProducerChain(
        platform: Platform,
        brandLastOrderDates: BrandLastOrderDates = BrandLastOrderDates(mapOf()),
    ): EmptyStateSuggestionGroups {
        val recentSearches = recentSearchesProducer.produce()
        val brandData = brandVisitsProducer.produce(retailerToken)

        return pillsProducer.produce(
            sessionData = sessionData,
            platform = platform,
            recentSearches = recentSearches,
            brandData = brandData,
            brandLastOrderDates = brandLastOrderDates,
            newProductsCounts = BrandNewProductsCounts(mapOf()),
        )
    }

    private fun setupRecentSearchesWithTimestamps(searchesWithTimestamps: List<Pair<String, Long>>) {
        every { querySuggestionsClient.getRetailerRecentSearchTerms() } returns
            GetRecentSearchTermsResponse(
                recentSearchTerms = searchesWithTimestamps.map { it.first },
                recentSearchTermsWithTimestamps = searchesWithTimestamps.map { (term, timestamp) ->
                    RecentSearchTermWithTimestamp(
                        searchTerm = term,
                        lastPerformedAtMillis = timestamp,
                    )
                },
            )
    }

    private fun setupBrandVisitsWithTimestamps(brandVisits: Map<Token<BRAND>, DateTime>) {
        every {
            transactor.callReplicaReadOnly<Map<Token<BRAND>, DateTime>>(any())
        } answers {
            val block = firstArg<(ReadSession) -> Map<Token<BRAND>, DateTime>>()
            block(mockk(relaxed = true))
        }
        every {
            RetailerBrandVisitQueries.getMostRecentVisitedBrandTokensWithTimestamps(any(), any(), any())
        } returns brandVisits
    }

    private fun setupBrandData(brands: Map<Token<BRAND>, LayoutBrand>) {
        every { wireCache.getBrandsByTokens(any<Collection<Token<BRAND>>>()) } returns brands
    }
}
