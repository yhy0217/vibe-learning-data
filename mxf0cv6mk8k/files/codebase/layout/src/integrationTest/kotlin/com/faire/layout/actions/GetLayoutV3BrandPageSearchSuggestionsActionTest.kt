package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSearchSuggestionSettings.DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.RECENT_SEARCHES
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.TRENDING
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiRequest
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion
import com.faire.proto.data.GetLayoutV3BrandPageSearchSuggestionsRequest
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.proto.data.SearchSuggestionsComponent.SearchSuggestionVariant
import com.faire.proto.data.TextDecorator
import com.faire.search.FaireSourceSuggestionCorpus
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SEARCH_QUERY_PRIMARY = "candles"
private const val SEARCH_QUERY_SECONDARY = "candles holder"
private const val SEARCH_QUERY_SECONDARY_EMPHASIS_TAIL = " holder"
private const val URL_ENCODED_SEARCH_QUERY_SECONDARY = "candles%20holder"

private const val SUGGESTION_TERM_ONE = "earrings"
private const val SUGGESTION_TERM_TWO = "necklaces"
private const val SUGGESTION_TERM_THREE = "bracelets"

private const val EMPTY_STATE_SECTION_TITLE_RECENT = "Recent Searches"
private const val EMPTY_STATE_SECTION_TITLE_TOP = "Top Searches"

private const val BRAND_PAGE_SEARCH_SUGGESTIONS_VIEW_INSTANCE_ID = "brand_page_search_suggestions"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class GetLayoutV3BrandPageSearchSuggestionsActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var action: GetLayoutV3BrandPageSearchSuggestionsAction

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `returns suggestions for typeahead query`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = brand.token.id,
                query = SEARCH_QUERY_PRIMARY,
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(
                    Suggestion(query = SEARCH_QUERY_PRIMARY, suggestionType = RECENT_SEARCHES),
                    Suggestion(query = SEARCH_QUERY_SECONDARY, suggestionType = TRENDING),
                ),
            ),
        )

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
            query = SEARCH_QUERY_PRIMARY,
        )

        assertThat(response.requestId).isNotNull()
        assertThat(response.viewLayout).isNotNull()

        val section = response.viewLayout!!.content.single()
        assertThat(section.isRequiredForInteractivity).isFalse()

        val component = section.layoutSection!!.components.single()
        assertThat(component.isRequiredForInteractivity).isFalse()
        with(component.searchSuggestionsComponent!!) {
            assertThat(title).isNull()
            assertThat(variant).isEqualTo(SearchSuggestionVariant.COLUMN)
            assertThat(items).hasSize(2)
            assertThat(items[0].variant).isEqualTo(ItemVariant.RECENT_SEARCH)
            assertThat(items[1].variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
            assertThat(items).allSatisfy { item ->
                assertThat(item.image).isNull()
                assertThat(item.text!!.maxLines).isEqualTo(1)
                assertThat(item.dismissRequest).isNull()
            }
            assertThat(items.map { it.eventId }).containsExactly(SEARCH_QUERY_PRIMARY, SEARCH_QUERY_SECONDARY)
            assertThat(items.map { it.actions.single().navigate!!.link }).containsExactly(
                "/brand/${brand.token}?fc=true&q=$SEARCH_QUERY_PRIMARY",
                "/brand/${brand.token}?fc=true&q=$URL_ENCODED_SEARCH_QUERY_SECONDARY",
            )
            val firstSegment = items[0].text!!.slateTextSegments.single()
            assertThat(firstSegment.content).isEqualTo(SEARCH_QUERY_PRIMARY)
            assertThat(firstSegment.decorators).isEmpty()
            val secondItemTextSegments = items[1].text!!.slateTextSegments
            assertThat(secondItemTextSegments.map { it.content })
                .containsExactly(SEARCH_QUERY_PRIMARY, SEARCH_QUERY_SECONDARY_EMPHASIS_TAIL)
            assertThat(secondItemTextSegments[0].decorators).isEmpty()
            assertThat(secondItemTextSegments[1].decorators).containsExactly(TextDecorator.EMPHASIS)
        }

        assertFlowLayoutComponentWidthsMatchComponentCount(section.layoutSection!!, expectedCount = 1)
    }

    @Test
    fun `returns empty state suggestions when no query`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = brand.token.id,
                query = "",
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(
                    Suggestion(query = SUGGESTION_TERM_ONE, suggestionType = RECENT_SEARCHES),
                    Suggestion(query = SUGGESTION_TERM_TWO, suggestionType = TRENDING),
                    Suggestion(query = SUGGESTION_TERM_THREE, suggestionType = TRENDING),
                ),
                referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE),
            ),
        )

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
        )

        assertThat(response.requestId).isNotNull()
        assertThat(response.viewLayout).isNotNull()

        with(response.viewLayout!!.content.single().layoutSection!!) {
            assertThat(components).hasSize(2)
            val recentSection = components[0].searchSuggestionsComponent!!
            assertThat(recentSection.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_RECENT)
            assertThat(recentSection.items).hasSize(1)
            assertThat(recentSection.items.single().eventId).isEqualTo(SUGGESTION_TERM_ONE)
            assertThat(recentSection.items.single().variant).isEqualTo(ItemVariant.RECENT_SEARCH)
            val topSection = components[1].searchSuggestionsComponent!!
            assertThat(topSection.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_TOP)
            assertThat(topSection.items).hasSize(2)
            assertThat(topSection.items.map { it.eventId }).containsExactly(SUGGESTION_TERM_TWO, SUGGESTION_TERM_THREE)
            assertThat(topSection.items).allSatisfy { item ->
                assertThat(item.variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
            }
            assertFlowLayoutComponentWidthsMatchComponentCount(this, expectedCount = 2)
        }
    }

    @Test
    fun `empty state returns only recent section when trending is empty`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = brand.token.id,
                query = "",
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(
                    Suggestion(query = SUGGESTION_TERM_ONE, suggestionType = RECENT_SEARCHES),
                    Suggestion(query = SUGGESTION_TERM_THREE, suggestionType = RECENT_SEARCHES),
                ),
                referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE),
            ),
        )

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
        )

        with(response.viewLayout!!.content.single().layoutSection!!) {
            assertThat(components).hasSize(1)
            val suggestionsComponent = components.single().searchSuggestionsComponent!!
            assertThat(suggestionsComponent.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_RECENT)
            assertThat(suggestionsComponent.items.map { it.eventId }).containsExactly(SUGGESTION_TERM_ONE, SUGGESTION_TERM_THREE)
            assertThat(suggestionsComponent.items).allSatisfy { item ->
                assertThat(item.variant).isEqualTo(ItemVariant.RECENT_SEARCH)
            }
            assertFlowLayoutComponentWidthsMatchComponentCount(this, expectedCount = 1)
        }
    }

    @Test
    fun `empty state returns only top searches section when recent is empty`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = brand.token.id,
                query = "",
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(
                    Suggestion(query = SUGGESTION_TERM_TWO, suggestionType = TRENDING),
                    Suggestion(query = SUGGESTION_TERM_THREE, suggestionType = TRENDING),
                ),
                referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE),
            ),
        )

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
        )

        with(response.viewLayout!!.content.single().layoutSection!!) {
            assertThat(components).hasSize(1)
            val suggestionsComponent = components.single().searchSuggestionsComponent!!
            assertThat(suggestionsComponent.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_TOP)
            assertThat(suggestionsComponent.items.map { it.eventId }).containsExactly(SUGGESTION_TERM_TWO, SUGGESTION_TERM_THREE)
            assertThat(suggestionsComponent.items).allSatisfy { item ->
                assertThat(item.variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
            }
            assertFlowLayoutComponentWidthsMatchComponentCount(this, expectedCount = 1)
        }
    }

    @Test
    fun `returns empty state suggestions when query is blank`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = brand.token.id,
                query = "   ",
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(
                    Suggestion(query = SUGGESTION_TERM_ONE, suggestionType = RECENT_SEARCHES),
                    Suggestion(query = SUGGESTION_TERM_TWO, suggestionType = TRENDING),
                    Suggestion(query = SUGGESTION_TERM_THREE, suggestionType = TRENDING),
                ),
                referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE),
            ),
        )

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
            query = "   ",
        )

        assertThat(response.requestId).isNotNull()
        assertThat(response.viewLayout).isNotNull()

        with(response.viewLayout!!.content.single().layoutSection!!) {
            assertThat(components).hasSize(2)
            val recentSection = components[0].searchSuggestionsComponent!!
            assertThat(recentSection.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_RECENT)
            assertThat(recentSection.items).hasSize(1)
            assertThat(recentSection.items.single().eventId).isEqualTo(SUGGESTION_TERM_ONE)
            assertThat(recentSection.items.single().variant).isEqualTo(ItemVariant.RECENT_SEARCH)
            val topSection = components[1].searchSuggestionsComponent!!
            assertThat(topSection.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_TOP)
            assertThat(topSection.items).hasSize(2)
            assertThat(topSection.items.map { it.eventId }).containsExactly(SUGGESTION_TERM_TWO, SUGGESTION_TERM_THREE)
            assertThat(topSection.items).allSatisfy { item ->
                assertThat(item.variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
            }
            assertFlowLayoutComponentWidthsMatchComponentCount(this, expectedCount = 2)
        }
    }

    @Test
    fun `returns empty state suggestions with section headers when query is non-alphanumeric`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = brand.token.id,
                query = "###",
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(
                    Suggestion(query = SUGGESTION_TERM_ONE, suggestionType = RECENT_SEARCHES),
                    Suggestion(query = SUGGESTION_TERM_TWO, suggestionType = TRENDING),
                    Suggestion(query = SUGGESTION_TERM_THREE, suggestionType = TRENDING),
                ),
                referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE),
            ),
        )

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
            query = "###",
        )

        assertThat(response.requestId).isNotNull()
        assertThat(response.viewLayout).isNotNull()

        with(response.viewLayout!!.content.single().layoutSection!!) {
            assertThat(components).hasSize(2)
            val recentSection = components[0].searchSuggestionsComponent!!
            assertThat(recentSection.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_RECENT)
            assertThat(recentSection.items).hasSize(1)
            assertThat(recentSection.items.single().eventId).isEqualTo(SUGGESTION_TERM_ONE)
            assertThat(recentSection.items.single().variant).isEqualTo(ItemVariant.RECENT_SEARCH)
            val topSection = components[1].searchSuggestionsComponent!!
            assertThat(topSection.title!!.slateTextSegments.single().content).isEqualTo(EMPTY_STATE_SECTION_TITLE_TOP)
            assertThat(topSection.items).hasSize(2)
            assertThat(topSection.items.map { it.eventId }).containsExactly(SUGGESTION_TERM_TWO, SUGGESTION_TERM_THREE)
            assertThat(topSection.items).allSatisfy { item ->
                assertThat(item.variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
            }
            assertFlowLayoutComponentWidthsMatchComponentCount(this, expectedCount = 2)
        }
    }

    @Test
    fun `returns empty response when no suggestions`() {
        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
            query = SEARCH_QUERY_PRIMARY,
        )

        assertThat(response.requestId).isNotNull()
        assertThat(response.viewLayout).isNull()
    }

    @Test
    fun `returns bad request when brand token is missing`() {
        assertThatThrownBy {
            action.apiGetLayoutV3BrandPageSearchSuggestions(
                GetLayoutV3BrandPageSearchSuggestionsRequest(query = SEARCH_QUERY_PRIMARY),
            )
        }.isBadRequest()
    }

    @Test
    fun `returns bad request when query is too long`() {
        val longQuery = "a".repeat(201)

        assertThatThrownBy {
            retailerUser.getBrandPageSearchSuggestions(
                brandToken = brand.token,
                query = longQuery,
            )
        }.isBadRequest()
    }

    @Test
    fun `view layout has correct display page type`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = brand.token.id,
                query = SEARCH_QUERY_PRIMARY,
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(Suggestion(query = SEARCH_QUERY_PRIMARY, suggestionType = TRENDING)),
            ),
        )

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
            query = SEARCH_QUERY_PRIMARY,
        )

        val loggingData = response.viewLayout!!.loggingData!!
        assertThat(loggingData.viewDisplayPage).isEqualTo(DisplayPageType.BRAND_PAGE_SEARCH_SUGGESTIONS)
        assertThat(loggingData.viewInstanceIdentifier).isEqualTo(BRAND_PAGE_SEARCH_SUGGESTIONS_VIEW_INSTANCE_ID)
    }

    @Test
    fun `returns empty response when kill switch is enabled`() {
        settingsMutator.writeSingleValue(DISABLE_BRAND_PAGE_SEARCH_SUGGESTIONS_260311, true)

        val response = retailerUser.getBrandPageSearchSuggestions(
            brandToken = brand.token,
            query = SEARCH_QUERY_PRIMARY,
        )

        assertThat(response.viewLayout).isNull()
        assertThat(response.requestId).isNull()
    }

    @Test
    fun `Faire Source shop endpoint requests the reserved corpus and ignores brandToken`() {
        searchServiceClient.setBrandPageSearchSuggestionsSduiResponse(
            request = GetBrandPageSearchSuggestionsSduiRequest(
                brandToken = FaireSourceSuggestionCorpus.BRAND_TOKEN_ID,
                query = SEARCH_QUERY_PRIMARY,
            ),
            response = GetBrandPageSearchSuggestionsSduiResponse(
                suggestions = listOf(Suggestion(query = SEARCH_QUERY_PRIMARY, suggestionType = TRENDING)),
            ),
        )

        val response = action.apiGetLayoutV3FaireSourceShopSearchSuggestions(
            GetLayoutV3BrandPageSearchSuggestionsRequest(
                brandToken = brand.token.id,
                query = SEARCH_QUERY_PRIMARY,
            ),
        )

        assertThat(response.requestId).isNotNull()
        assertThat(response.viewLayout).isNotNull()
        val items = response.viewLayout!!.content.single().layoutSection!!.components.single()
            .searchSuggestionsComponent!!.items
        assertThat(items).hasSize(1)
        assertThat(items.single().actions.single().navigate!!.link)
            .isEqualTo("/source?query=$SEARCH_QUERY_PRIMARY")
    }

    private fun assertFlowLayoutComponentWidthsMatchComponentCount(
        layoutSection: LayoutSection,
        expectedCount: Int,
    ) {
        val expected = List(expectedCount) { 100f }
        with(layoutSection.layout!!.flowLayout!!.componentWidths!!) {
            assertThat(mobileAndAbove).containsExactlyElementsOf(expected)
            assertThat(tabletAndAbove).containsExactlyElementsOf(expected)
            assertThat(desktopAndAbove).containsExactlyElementsOf(expected)
            assertThat(xLargeAndAbove).containsExactlyElementsOf(expected)
        }
    }
}
