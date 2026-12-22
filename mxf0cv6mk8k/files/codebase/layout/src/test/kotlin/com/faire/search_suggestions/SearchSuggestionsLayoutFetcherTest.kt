package com.faire.search_suggestions

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutSearchSuggestionSettings.BSR_SEARCH_BAR_REFRESH_XP_261126
import com.faire.layout.LayoutSearchSuggestionSettings.MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB
import com.faire.localization.StringTranslator
import com.faire.proto.data.GetLayoutV3SearchSuggestionsRequest
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.slate.foundations.Color
import com.faire.search.SearchCoreSettings.TYPEAHEAD_HETEROGENEOUS_RANKING_261116
import com.faire.search_suggestions.producers.SearchSuggestionsFetcher
import com.faire.search_suggestions.producers.typeahead.EmptyStateSuggestionGroups
import com.faire.search_suggestions.producers.typeahead.TypeaheadSuggestionGroups
import com.faire.settings.Settings
import com.faire.suggestions.SearchSuggestionsImpressionRecorder
import com.faire.suggestions.SuggestionCandidateKey.Companion.candidateKey
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchSuggestionsLayoutFetcherTest {

    private val searchSuggestionsFetcher = mockk<SearchSuggestionsFetcher>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val sessionDataProvider = mockk<SessionDataProvider>(relaxed = true)
    private val settings = mockk<Settings>()
    private val searchSuggestionsImpressionRecorder = mockk<SearchSuggestionsImpressionRecorder>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>()
    private val requestInformation = mockk<RequestInformation>()

    private lateinit var fetcher: SearchSuggestionsLayoutFetcher

    @BeforeEach
    fun setUp() {
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns null
        every { actionScopedRequestInformation.getOrThrow() } returns requestInformation
        every { stringTranslator.get(any<String>()) } returns "Brands"
        every { settings.get(any<RetailerSessionData>(), TYPEAHEAD_HETEROGENEOUS_RANKING_261116) } returns false
        every { settings.get(any<RetailerSessionData>(), BSR_SEARCH_BAR_REFRESH_XP_261126) } returns false
        every { settings.get(any<RetailerSessionData>(), MOBILE_TYPEAHEAD_INDEPENDENT_BRAND_CAP_260812) } returns false
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_MOBILE) } returns 13
        every { settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_RESULTS_WEB) } returns 15

        fetcher = SearchSuggestionsLayoutFetcher(
            searchSuggestionsFetcher = searchSuggestionsFetcher,
            actionScopedRequestInformation = actionScopedRequestInformation,
            sessionDataProvider = sessionDataProvider,
            settings = settings,
            searchSuggestionsImpressionRecorder = searchSuggestionsImpressionRecorder,
            stringTranslator = stringTranslator,
        )
    }

    @Test
    fun `showR2BBanner is surfaced in response when true`() {
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH, eventId = "q1"),
                ),
                brandItems = listOf(),
                showR2BBanner = true,
            )

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        assertThat(response.showR2BBanner).isTrue()
    }

    @Test
    fun `showR2BBanner is surfaced in response when false`() {
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH, eventId = "q1"),
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH, eventId = "q2"),
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH, eventId = "q3"),
                ),
                brandItems = listOf(
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.RECENT_BRAND, eventId = "b1"),
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.RECENT_BRAND, eventId = "b2"),
                ),
                showR2BBanner = false,
            )

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        assertThat(response.showR2BBanner).isFalse()
    }

    @Test
    fun `typeahead records impressions exactly once`() {
        val brandItem = SearchSuggestionItem(
            variant = SearchSuggestionItem.ItemVariant.RECENT_BRAND,
            eventId = "b_brand1",
        )
        val queryItem = SearchSuggestionItem(
            variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH,
            eventId = "candles",
        )
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(queryItem),
                brandItems = listOf(brandItem),
            )

        fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        verify(exactly = 1) {
            searchSuggestionsImpressionRecorder.maybeRecordEventAndImpressionForItems(
                request = any(),
                requestId = any(),
                items = listOf(queryItem, brandItem),
                rankerScores = mapOf(),
            )
        }
    }

    @Test
    fun `typeahead forwards candidate ranker scores to the impression recorder`() {
        val brandItem = SearchSuggestionItem(
            variant = SearchSuggestionItem.ItemVariant.RECENT_BRAND,
            eventId = "b_brand1",
        )
        val queryItem = SearchSuggestionItem(
            variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH,
            eventId = "candles",
        )
        val rankerScores = mapOf(queryItem.candidateKey() to 0.9, brandItem.candidateKey() to 0.1)
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(queryItem),
                brandItems = listOf(brandItem),
                rankerScores = rankerScores,
            )

        fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        verify(exactly = 1) {
            searchSuggestionsImpressionRecorder.maybeRecordEventAndImpressionForItems(
                request = any(),
                requestId = any(),
                items = listOf(queryItem, brandItem),
                rankerScores = rankerScores,
            )
        }
    }

    @Test
    fun `empty state records impressions exactly once`() {
        every { sessionDataProvider.get() } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns "r_test".toToken<RETAILER>()
        }
        val brandItem = SearchSuggestionItem(
            variant = SearchSuggestionItem.ItemVariant.RECENT_BRAND,
            eventId = "b_brand1",
        )
        val searchItem = SearchSuggestionItem(
            variant = SearchSuggestionItem.ItemVariant.RECENT_SEARCH,
            eventId = "candles",
        )
        every { searchSuggestionsFetcher.fetchForEmptyState(any(), any(), any()) } returns
            EmptyStateSuggestionGroups(
                mainItems = listOf(searchItem, brandItem),
            )

        fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = null),
        )

        verify(exactly = 1) {
            searchSuggestionsImpressionRecorder.maybeRecordEventAndImpressionForItems(
                request = any(),
                requestId = any(),
                items = listOf(searchItem, brandItem),
                rankerScores = mapOf(),
            )
        }
    }

    @Test
    fun `empty state returns no view layout when there are no suggestions`() {
        every { searchSuggestionsFetcher.fetchForEmptyState(any(), any(), any()) } returns
            EmptyStateSuggestionGroups(mainItems = listOf())

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = null),
        )

        assertThat(response.viewLayout).isNull()
    }

    @Test
    fun `suggestion components have no bottom spacing - section handles padding`() {
        every { sessionDataProvider.get() } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns "r_test".toToken<RETAILER>()
        }
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH, eventId = "q1"),
                ),
                brandItems = listOf(),
            )

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        val components = response.viewLayout!!.content.single().layoutSection!!.components
        val suggestions = components.filter { it.searchSuggestionsComponent != null }
        for (suggestion in suggestions) {
            assertThat(suggestion.style?.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
            assertThat(suggestion.style?.responsiveBottomSpacing).isNull()
        }

        val sectionStyle = response.viewLayout!!.content.single().style
        assertThat(sectionStyle?.responsiveBottomPadding?.mobileAndAbove).isEqualTo(Spacing.S)
        assertThat(sectionStyle?.responsiveBottomPadding?.tabletAndAbove).isEqualTo(Spacing.R)
    }

    @ParameterizedTest(name = "xpOn={0} -> top padding {1} / tablet {2}")
    @CsvSource("false, S, R", "true, XS,")
    fun `section top padding follows BSR_SEARCH_BAR_REFRESH_XP_261126`(
        isXpOn: Boolean,
        expectedMobileTopPadding: Spacing,
        expectedTabletTopPadding: Spacing?,
    ) {
        every { settings.get(any<RetailerSessionData>(), BSR_SEARCH_BAR_REFRESH_XP_261126) } returns isXpOn
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH, eventId = "q1"),
                ),
                brandItems = listOf(),
            )

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        val topPadding = response.viewLayout!!.content.single().style?.responsiveTopPadding
        assertThat(topPadding?.mobileAndAbove).isEqualTo(expectedMobileTopPadding)
        assertThat(topPadding?.tabletAndAbove).isEqualTo(expectedTabletTopPadding)
    }

    @ParameterizedTest(name = "xpOn={0} -> type={1}, color={2}")
    @CsvSource("false, PARAGRAPH,", "true, LABEL, TEXT_SUBDUED")
    fun `brands header style follows BSR_SEARCH_BAR_REFRESH_XP_261126`(
        isXpOn: Boolean,
        expectedType: TextStyleType,
        expectedColor: Color?,
    ) {
        every { settings.get(any<RetailerSessionData>(), BSR_SEARCH_BAR_REFRESH_XP_261126) } returns isXpOn
        val brandItem = SearchSuggestionItem(
            variant = SearchSuggestionItem.ItemVariant.RECENT_BRAND,
            eventId = "b_brand1",
        )
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(),
                brandItems = listOf(brandItem),
            )

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        val components = response.viewLayout!!.content.single().layoutSection!!.components
        val brandsComponent = components.first { it.searchSuggestionsComponent?.title != null }
        val titleText = brandsComponent.searchSuggestionsComponent!!.title!!
        val titleSegment = titleText.slateTextSegments.single()

        assertThat(titleSegment.type).isEqualTo(expectedType)
        assertThat(titleSegment.textColor?.slateColor).isEqualTo(expectedColor)
        assertThat(titleSegment.decorators).containsExactly(TextDecorator.EMPHASIS)
        assertThat(titleText.textJustification).isEqualTo(TextJustification.START)
    }

    @ParameterizedTest(name = "isMobileApp={0}, xpOn={1} -> title={2}")
    @CsvSource("false, true, Recent", "false, false,", "true, true,")
    fun `empty state has a Recent title only on web when BSR_SEARCH_BAR_REFRESH_XP_261126 is on`(
        isMobileApp: Boolean,
        isXpOn: Boolean,
        expectedTitle: String?,
    ) {
        every { requestInformation.isMobileApp } returns isMobileApp
        every { settings.get(any<RetailerSessionData>(), BSR_SEARCH_BAR_REFRESH_XP_261126) } returns isXpOn
        every { stringTranslator.get("search_suggestions.empty_page.recent") } returns "Recent"

        val title = getEmptyStateTitle()

        assertThat(title?.slateTextSegments?.single()?.content).isEqualTo(expectedTitle)
    }

    @Test
    fun `section has stable identifier for suggestions only`() {
        every { searchSuggestionsFetcher.fetchForTypeahead(any(), any(), any(), any()) } returns
            TypeaheadSuggestionGroups(
                mainItems = listOf(
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.SUGGESTED_SEARCH, eventId = "q1"),
                ),
                brandItems = listOf(),
            )

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = "candles"),
        )

        val sectionId = response.viewLayout!!.content.single().id
        assertThat(sectionId).isEqualTo("search_suggestions_main")
    }

    private fun getEmptyStateTitle(): SDUIText? {
        every { sessionDataProvider.get() } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns "r_test".toToken<RETAILER>()
        }
        every { searchSuggestionsFetcher.fetchForEmptyState(any(), any(), any()) } returns
            EmptyStateSuggestionGroups(
                mainItems = listOf(
                    SearchSuggestionItem(variant = SearchSuggestionItem.ItemVariant.RECENT_SEARCH, eventId = "candles"),
                ),
            )

        val response = fetcher.getSuggestions(
            retailerToken = "r_test".toToken<RETAILER>(),
            request = GetLayoutV3SearchSuggestionsRequest(query = null),
        )

        return response.viewLayout!!.content.single().layoutSection!!.components
            .single { it.searchSuggestionsComponent != null }
            .searchSuggestionsComponent!!
            .title
    }
}
