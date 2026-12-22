package com.faire.brand_page_search_suggestions.producers

import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.LayoutComponentTestModule
import com.faire.proto.data.Component
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_AUTOCOMPLETE
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TEST_REQUEST_ID = "test_request_id"
private const val TEST_ITEM_EVENT_ID_A = "test_item_event_a"
private const val TEST_ITEM_EVENT_ID_B = "test_item_event_b"
private const val TEST_ITEM_EVENT_ID_C = "test_item_event_c"
private const val ENGLISH_SECTION_TITLE_RECENT_SEARCHES = "Recent Searches"
private const val ENGLISH_SECTION_TITLE_TOP_SEARCHES = "Top Searches"
private const val ENGLISH_SECTION_TITLE_PRODUCTS = "Products"
private const val TYPEAHEAD_COMPONENT_NAME = "brand_page_search_suggestions_typeahead"
private const val PRODUCTS_COMPONENT_NAME = "brand_page_search_suggestions_products"
private const val PRODUCT_EVENT_ID_RECENTLY_VIEWED = "p_rv"
private const val PRODUCT_EVENT_ID_PREVIOUSLY_ORDERED = "p_po"
private const val PRODUCT_EVENT_ID_BESTSELLER = "p_bs"
private val EMPTY_STATE_RESPONSE = GetBrandPageSearchSuggestionsSduiResponse(
    referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE),
)
private val TYPEAHEAD_RESPONSE = GetBrandPageSearchSuggestionsSduiResponse(
    referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_AUTOCOMPLETE),
)

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionsContainerProducerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            install(TestStringTranslatorModule)
            install(SeededLocaleKeyModule)
        }
    }

    @Inject
    private lateinit var producer: BrandPageSearchSuggestionsContainerProducer

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `produce returns recent and trending containers when both present`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_A)),
            trendingRaw = listOf(createItem(TEST_ITEM_EVENT_ID_B)),
            productResult = Result.success(listOf()),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result).hasSize(2)
        assertThat(result[0].sectionTitleText()).isEqualTo(ENGLISH_SECTION_TITLE_RECENT_SEARCHES)
        assertThat(result[1].sectionTitleText()).isEqualTo(ENGLISH_SECTION_TITLE_TOP_SEARCHES)
    }

    @Test
    fun `produce returns only recent container when only recent items present`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_A)),
            trendingRaw = listOf(),
            productResult = Result.success(listOf()),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().sectionTitleText()).isEqualTo(ENGLISH_SECTION_TITLE_RECENT_SEARCHES)
    }

    @Test
    fun `produce returns only trending container when only trending items present`() {
        val result = produceInActionScope(
            recentRaw = listOf(),
            trendingRaw = listOf(createItem(TEST_ITEM_EVENT_ID_B)),
            productResult = Result.success(listOf()),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().sectionTitleText()).isEqualTo(ENGLISH_SECTION_TITLE_TOP_SEARCHES)
    }

    @Test
    fun `produce returns only typeahead container when only typeahead items present`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_C)),
            trendingRaw = listOf(),
            productResult = Result.success(listOf()),
            response = TYPEAHEAD_RESPONSE,
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().searchSuggestionsComponent!!.title).isNull()
    }

    @Test
    fun `produce returns empty list when all item groups are empty`() {
        val result = produceInActionScope(
            recentRaw = listOf(),
            trendingRaw = listOf(),
            productResult = Result.success(listOf()),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produce returns products container with title when only product items present`() {
        val result = produceInActionScope(
            recentRaw = listOf(),
            trendingRaw = listOf(),
            productResult = Result.success(listOf(createProductItem(TEST_ITEM_EVENT_ID_A))),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result).hasSize(1)
        with(result.single()) {
            assertThat(sectionTitleText()).isEqualTo(ENGLISH_SECTION_TITLE_PRODUCTS)
            assertThat(loggingData!!.componentName).isEqualTo(PRODUCTS_COMPONENT_NAME)
            assertThat(searchSuggestionsComponent!!.items.single().variant).isEqualTo(ItemVariant.PRODUCT)
        }
    }

    @Test
    fun `produce orders recent trending then products when all groups present`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_A)),
            trendingRaw = listOf(createItem(TEST_ITEM_EVENT_ID_B)),
            productResult = Result.success(listOf(createProductItem(TEST_ITEM_EVENT_ID_C))),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result.map { it.sectionTitleText() }).containsExactly(
            ENGLISH_SECTION_TITLE_RECENT_SEARCHES,
            ENGLISH_SECTION_TITLE_TOP_SEARCHES,
            ENGLISH_SECTION_TITLE_PRODUCTS,
        )
        assertThat(result.last().loggingData!!.componentName).isEqualTo(PRODUCTS_COMPONENT_NAME)
    }

    @Test
    fun `produce omits products section when product items result is failure`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_A)),
            trendingRaw = listOf(),
            productResult = Result.failure(RuntimeException("simulated timeout")),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().sectionTitleText()).isEqualTo(ENGLISH_SECTION_TITLE_RECENT_SEARCHES)
    }

    @Test
    fun `items are tagged with BPSS surface tokens by inferred referrer`() {
        val result = produceInActionScope(
            recentRaw = listOf(
                createItem(TEST_ITEM_EVENT_ID_A).copy(
                    variant = ItemVariant.RECENT_SEARCH,
                    surfaceToken = SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENT_SEARCHES,
                ),
            ),
            trendingRaw = listOf(
                createItem(TEST_ITEM_EVENT_ID_B).copy(
                    variant = ItemVariant.SUGGESTED_SEARCH,
                    surfaceToken = SearchRequestReferrerType.BRAND_PAGE_SEARCH_TOP_SEARCHES,
                ),
            ),
            productResult = Result.success(
                listOf(
                    SearchSuggestionItem(
                        eventId = PRODUCT_EVENT_ID_RECENTLY_VIEWED,
                        variant = ItemVariant.PRODUCT,
                        surfaceToken = SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENTLY_VIEWED_PRODUCTS,
                    ),
                    SearchSuggestionItem(
                        eventId = PRODUCT_EVENT_ID_PREVIOUSLY_ORDERED,
                        variant = ItemVariant.PRODUCT,
                        surfaceToken = SearchRequestReferrerType.BRAND_PAGE_SEARCH_PREVIOUSLY_ORDERED_PRODUCTS,
                    ),
                    SearchSuggestionItem(
                        eventId = PRODUCT_EVENT_ID_BESTSELLER,
                        variant = ItemVariant.PRODUCT,
                        surfaceToken = SearchRequestReferrerType.BRAND_PAGE_SEARCH_BESTSELLER_PRODUCTS,
                    ),
                ),
            ),
            response = EMPTY_STATE_RESPONSE,
        )

        val tokensByEventId = result.flatMap { component ->
            component.searchSuggestionsComponent!!.items.map { it.eventId to it.surfaceToken }
        }.toMap()
        assertThat(tokensByEventId).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                TEST_ITEM_EVENT_ID_A to SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENT_SEARCHES,
                TEST_ITEM_EVENT_ID_B to SearchRequestReferrerType.BRAND_PAGE_SEARCH_TOP_SEARCHES,
                PRODUCT_EVENT_ID_RECENTLY_VIEWED to SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENTLY_VIEWED_PRODUCTS,
                PRODUCT_EVENT_ID_PREVIOUSLY_ORDERED to SearchRequestReferrerType.BRAND_PAGE_SEARCH_PREVIOUSLY_ORDERED_PRODUCTS,
                PRODUCT_EVENT_ID_BESTSELLER to SearchRequestReferrerType.BRAND_PAGE_SEARCH_BESTSELLER_PRODUCTS,
            ),
        )
    }

    @Test
    fun `typeahead query merges recent trending and products into single typeahead section`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_A)),
            trendingRaw = listOf(createItem(TEST_ITEM_EVENT_ID_B)),
            productResult = Result.success(listOf(createProductItem(TEST_ITEM_EVENT_ID_C))),
            response = TYPEAHEAD_RESPONSE,
        )

        assertThat(result).hasSize(1)
        val container = result.single()
        val component = container.searchSuggestionsComponent!!
        assertThat(container.loggingData!!.componentName).isEqualTo(TYPEAHEAD_COMPONENT_NAME)
        with(component) {
            assertThat(title).isNull()
            assertThat(items.map { it.eventId }).containsExactly(
                TEST_ITEM_EVENT_ID_A,
                TEST_ITEM_EVENT_ID_B,
                TEST_ITEM_EVENT_ID_C,
            )
        }
    }

    @Test
    fun `containers are not required for interactivity`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_A)),
            trendingRaw = listOf(createItem(TEST_ITEM_EVENT_ID_B)),
            productResult = Result.success(listOf(createProductItem(TEST_ITEM_EVENT_ID_C))),
            response = EMPTY_STATE_RESPONSE,
        )

        assertThat(result).hasSize(3)
        assertThat(result).allSatisfy { assertThat(it.isRequiredForInteractivity).isFalse() }
    }

    @Test
    fun `typeahead container is not required for interactivity`() {
        val result = produceInActionScope(
            recentRaw = listOf(createItem(TEST_ITEM_EVENT_ID_A)),
            trendingRaw = listOf(),
            productResult = Result.success(listOf()),
            response = TYPEAHEAD_RESPONSE,
        )

        assertThat(result.single().isRequiredForInteractivity).isFalse()
    }

    private fun produceInActionScope(
        recentRaw: List<SearchSuggestionItem>,
        trendingRaw: List<SearchSuggestionItem>,
        productResult: Result<List<SearchSuggestionItem>>,
        response: GetBrandPageSearchSuggestionsSduiResponse,
    ): List<Component> {
        return actionScopedRequestInformationProvider.enteringActionScope {
            producer.produce(
                recentSearchItemsRaw = recentRaw,
                trendingSearchItemsRaw = trendingRaw,
                productItemsResult = productResult,
                response = response,
                requestId = TEST_REQUEST_ID,
            )
        }
    }

    private fun createItem(eventId: String): SearchSuggestionItem {
        return SearchSuggestionItem(eventId = eventId, variant = ItemVariant.SUGGESTED_SEARCH)
    }

    private fun createProductItem(eventId: String): SearchSuggestionItem {
        return SearchSuggestionItem(eventId = eventId, variant = ItemVariant.PRODUCT)
    }

    private fun Component.sectionTitleText(): String? {
        return searchSuggestionsComponent?.title?.slateTextSegments?.singleOrNull()?.content
    }
}
