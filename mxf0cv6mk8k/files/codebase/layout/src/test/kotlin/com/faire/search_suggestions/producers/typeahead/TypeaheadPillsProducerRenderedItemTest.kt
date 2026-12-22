package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_BRAND_METADATA_260831
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD
import com.faire.layout.server_driven_ui_converters.utils.SDUIImageFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.LocaleKey
import com.faire.proto.data.Action
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Radius
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.proto.data.SearchSuggestionItemMetadata
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutBrand
import com.faire.search.SearchCoreSettings.SHADOW_LOG_SCORE_260526
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_BRAND_CAP
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_QUERY_SUGGESTION_CAP
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETERO_POST_RANKING_RECENT_SEARCH_CAP
import com.faire.search.SuggestionRankingResult
import com.faire.settings.Settings
import com.faire.suggestions.SuggestionCandidateKey.Companion.candidateKey
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val QUERY = "candle"
private const val RECENT_SEARCH = "candles"
private const val QUERY_SUGGESTION = "candlestick"
private const val BRAND_NAME = "Candleco"
private const val BRAND_TOKEN = "b_candleco"
private const val BRAND_IMAGE_URL = "https://cdn.faire.com/candleco.jpg"
private const val BASE_URL = "https://www.faire.com"
private const val RECENT_SEARCH_TIMESTAMP = 1L

/**
 * Locks every rendered [SearchSuggestionItem] field so the upcoming retrieve/rank/select/enrich
 * split cannot change what ships. Stubs `retailerPortalPath`, which both URL extensions delegate to,
 * so links and refTypes are asserted rather than swallowed by the relaxed mock the other tests use.
 *
 * Expectations are hand-written, not captured output, so there is no golden file to regenerate.
 */
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class TypeaheadPillsProducerRenderedItemTest {

    private val settings = mockk<Settings>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val brandSubtitleBuilder = mockk<BrandSubtitleBuilder>(relaxed = true)
    private val recentSearchSubtitleBuilder = mockk<RecentSearchSubtitleBuilder>()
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
        every { urlFactory.retailerPortalPath(any(), any(), any()) } answers {
            val path = firstArg<String>()
            val paramsBuilder = thirdArg<(HttpUrl.Builder.() -> Unit)?>()
            BASE_URL.toHttpUrl().resolve(path)!!.newBuilder().apply { paramsBuilder?.invoke(this) }.build()
        }

        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB) } returns 15
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_HETERO_MAX_RESULTS_WEB) } returns 15
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD) } returns 0
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns false
        every { settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526) } returns false
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_RECENT_SEARCH_CAP) } returns 5
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_QUERY_SUGGESTION_CAP) } returns 10
        every { settings.get(TYPEAHEAD_HETERO_POST_RANKING_BRAND_CAP) } returns 5
        every { settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116) } returns false
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns false
        every {
            settings.get(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns false

        producer = TypeaheadPillsProducer(
            urlFactoryBuilderProvider,
            settings,
            brandSubtitleBuilder,
            recentSearchSubtitleBuilder,
            suggestionRankingService,
            localeKeyProvider,
        )
    }

    @Test
    fun `renders every field of each suggestion variant`() {
        val groups = produce()

        with(groups.mainItems.first { it.variant == ItemVariant.RECENT_SEARCH }) {
            assertThat(eventId).isEqualTo(RECENT_SEARCH)
            assertThat(text).isEqualTo(expectedText(plain(QUERY), emphasized("s")))
            assertThat(image).isNull()
            assertThat(metadata).isNull()
            assertThat(surfaceToken).isNull()
            assertThat(actions).containsExactly(
                navigateTo("/search?q=$RECENT_SEARCH&refType=SUGGESTIONS_RECENT_SEARCHES"),
            )
            assertThat(dismissRequest).isEqualTo(
                DismissSearchSuggestionRequest(
                    dismissSearch = DismissSearchSuggestionRequest.DismissRecentSearch(query = RECENT_SEARCH),
                ),
            )
        }

        with(groups.mainItems.first { it.variant == ItemVariant.SUGGESTED_SEARCH }) {
            assertThat(eventId).isEqualTo(QUERY_SUGGESTION)
            assertThat(text).isEqualTo(expectedText(plain(QUERY), emphasized("stick")))
            assertThat(image).isNull()
            assertThat(metadata).isNull()
            assertThat(surfaceToken).isNull()
            assertThat(dismissRequest).isNull()
            assertThat(actions).containsExactly(
                navigateTo("/search?q=$QUERY_SUGGESTION&refType=SUGGESTIONS_SEARCH_QUERIES"),
            )
        }

        with(groups.brandItems.single()) {
            assertThat(variant).isEqualTo(ItemVariant.RECENT_BRAND)
            assertThat(eventId).isEqualTo(BRAND_TOKEN)
            assertThat(text).isEqualTo(expectedText(plain("Candle"), emphasized("co")))
            assertThat(metadata).isNull()
            assertThat(surfaceToken).isNull()
            assertThat(dismissRequest).isNull()
            assertThat(image).isEqualTo(
                SDUIImageFactory.createSDUIImage(
                    url = BRAND_IMAGE_URL,
                    altText = "",
                    cornerRadius = Radius.RADIUS_PILL,
                ),
            )
            assertThat(actions).containsExactly(navigateTo("/brand/$BRAND_TOKEN?refType=SUGGESTIONS_BRANDS"))
        }
    }

    @Test
    fun `keeps recents ahead of queries in main items with brands split out`() {
        val groups = produce()

        with(groups) {
            assertThat(mainItems.map { it.eventId }).containsExactly(RECENT_SEARCH, QUERY_SUGGESTION)
            assertThat(brandItems.map { it.eventId }).containsExactly(BRAND_TOKEN)
        }
    }

    @Test
    fun `heterogeneous mode merges into one list ordered by ranker score with brands last`() {
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } answers {
            SuggestionRankingResult.success(
                firstArg<List<SearchSuggestionItem>>().associate { item ->
                    item.candidateKey() to when (item.eventId) {
                        QUERY_SUGGESTION -> 0.9
                        BRAND_TOKEN -> 0.5
                        else -> 0.1
                    }
                },
            )
        }

        val groups = produce()

        with(groups) {
            assertThat(mainItems.map { it.eventId })
                .containsExactly(QUERY_SUGGESTION, RECENT_SEARCH, BRAND_TOKEN)
            assertThat(brandItems).isEmpty()
        }
    }

    @Test
    fun `shadow mode omits rankerScores when ranking fails`() {
        every { settings.get(any<RetailerSessionData>(), SHADOW_LOG_SCORE_260526) } returns true
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } returns
            SuggestionRankingResult.FAILED

        val groups = produce()

        with(groups) {
            assertThat(rankerScores).isEmpty()
            assertThat(mainItems.map { it.eventId }).containsExactly(RECENT_SEARCH, QUERY_SUGGESTION)
            assertThat(brandItems.map { it.eventId }).containsExactly(BRAND_TOKEN)
        }
    }

    /**
     * Compares the whole [SDUIText] so the canonical `richText` clients actually render is locked
     * alongside the legacy segments, and so a future field cannot be added without being asserted.
     */
    private fun expectedText(vararg segments: SDUIText.SDUITextSegment): SDUIText =
        SDUITextFactory.createFromSegments(*segments, maxLines = 1)

    private fun plain(content: String): SDUIText.SDUITextSegment =
        SDUITextFactory.createSegment(content = content, type = TextStyleType.PARAGRAPH)

    private fun emphasized(content: String): SDUIText.SDUITextSegment = SDUITextFactory.createSegment(
        content = content,
        type = TextStyleType.PARAGRAPH,
        decorators = listOf(TextDecorator.EMPHASIS),
    )

    @Test
    fun `a brand winning from past the display cap still gets a subtitle`() {
        val beyondCap = LayoutBrand(token = "b_beyondcap", name = "Beyond Cap")
        val subtitle = SearchSuggestionItemMetadata(
            subtitle = SDUITextFactory.createSDUIText(content = "Home Decor", type = TextStyleType.LABEL),
        )
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_SUGGESTIONS_BRAND_METADATA_260831)
        } returns true
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns true
        // No last-order date for it, so this is the category fallback.
        every {
            brandSubtitleBuilder.buildMetadata(beyondCap, any(), any(), any(), any())
        } returns subtitle
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } answers {
            SuggestionRankingResult.success(
                firstArg<List<SearchSuggestionItem>>().associate { item ->
                    item.candidateKey() to if (item.eventId == "b_beyondcap") 1.0 else 0.1
                },
            )
        }

        val groups = produce(beyondCapBrand = beyondCap)

        assertThat(groups.mainItems.single { it.eventId == "b_beyondcap" }.metadata).isEqualTo(subtitle)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `recent searches carry a searched-ago subtitle only in heterogeneous mode`(heterogeneous: Boolean) {
        val subtitle = SuggestionSubtitleMetadataFactory.create("Searched 2 weeks ago", heterogeneous = true)
        every { settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116) } returns true
        every { recentSearchSubtitleBuilder.buildMetadata(RECENT_SEARCH_TIMESTAMP) } returns subtitle
        every {
            settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns heterogeneous
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116)
        } returns heterogeneous
        every { suggestionRankingService.rankCandidates(any(), any(), any(), any(), any()) } returns
            SuggestionRankingResult.FAILED

        val groups = produce()

        assertThat(groups.mainItems.first { it.variant == ItemVariant.RECENT_SEARCH }.metadata)
            .isEqualTo(if (heterogeneous) subtitle else null)
    }

    private fun navigateTo(link: String): Action = Action(NavigateAction(link = link))

    private fun produce(
        querySuggestions: List<String> = listOf(QUERY_SUGGESTION),
        beyondCapBrand: LayoutBrand? = null,
    ): TypeaheadSuggestionGroups {
        val brands: Map<Token<BRAND>, LayoutBrand> = mapOf(
            BRAND_TOKEN.toToken<BRAND>() to LayoutBrand(
                token = BRAND_TOKEN,
                name = BRAND_NAME,
                profileImage = Image(url = BRAND_IMAGE_URL),
            ),
        )
        val recentSearches = listOf(RecentSearchWithTimestamp(searchTerm = RECENT_SEARCH, timestampMillis = RECENT_SEARCH_TIMESTAMP))

        return producer.produce(
            sessionData = sessionData,
            query = QUERY,
            platform = Platform.WEB,
            requestId = "test-request-id",
            recentSearches = TypeaheadRecentSearchesResult(
                displayRecentSearches = recentSearches,
                retrievedRecentSearches = recentSearches,
            ),
            // Only in the retrieved pool, so it never gets a rendered display pill to reuse.
            brandSuggestions = TypeaheadBrandSuggestions(
                displayBrands = brands,
                retrievedBrands = brands + listOfNotNull(beyondCapBrand)
                    .associateBy { it.token!!.toToken<BRAND>() },
            ),
            brands = brands,
            querySuggestions = querySuggestions,
            newProductsCounts = BrandNewProductsCounts(mapOf()),
            brandLastOrderDates = BrandLastOrderDates(mapOf()),
            brandCartEngagement = BrandCartEngagement(setOf()),
        )
    }
}
