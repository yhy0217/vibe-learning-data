package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_MOBILE
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB
import com.faire.layout.brandPage
import com.faire.layout.searchPageUrl
import com.faire.layout.server_driven_ui_converters.utils.SDUIImageFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.DismissSearchSuggestionRequest.DismissRecentBrand
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Radius
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Empty state suggestion items as a single consolidated list, rendered by the layout fetcher as
 * one component with no separate "Brands" header.
 *
 * [mainItems] holds recent searches and brands merged and sorted by recency, with
 * [EmptyStatePillsProducer.ensureBrandPlacement] guaranteeing brand visibility in the first slots.
 * This is the same unified-list pathway shared with the typeahead producer and the seam where a
 * future ranking algorithm can replace the recency sort.
 */
internal data class EmptyStateSuggestionGroups(
    val mainItems: List<SearchSuggestionItem>,
)

/**
 * Producer that assembles all empty state suggestion items from the collected data into a single
 * consolidated [EmptyStateSuggestionGroups.mainItems] list, sorted by recency with
 * [ensureBrandPlacement] guaranteeing brand visibility in the first slots.
 *
 * Brand items carry a metadata subtitle when [BrandMetadataGate.isEnabled], since this surface has
 * no "Brands" header to identify them otherwise.
 */
@Singleton
internal class EmptyStatePillsProducer @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val settings: Settings,
    private val brandSubtitleBuilder: BrandSubtitleBuilder,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData?,
        platform: Platform,
        @EmptyStateRecentSearches recentSearches: List<RecentSearchWithTimestamp>,
        brandData: EmptyStateBrandDataResult,
        brandLastOrderDates: BrandLastOrderDates,
        newProductsCounts: BrandNewProductsCounts,
    ): EmptyStateSuggestionGroups {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val maxResults = getMaxResultsForPlatform(platform)
        val showSubtitle = RetailerSessionData.fromSessionData(sessionData)?.let {
            BrandMetadataGate.isEnabled(settings, it, recordAssignment = true)
        } ?: false
        val searchItems = recentSearches.map { recentSearch ->
            TimestampedItem(
                item = createRecentSearchItem(recentSearch.searchTerm, urlFactory)
                    .copy(lastActivityAtMillis = recentSearch.timestampMillis),
                timestampMillis = recentSearch.timestampMillis,
            )
        }

        val brandItems = brandData.brands.mapNotNull { (token, brand) ->
            val timestamp = brandData.timestamps[token] ?: return@mapNotNull null
            TimestampedItem(
                item = createBrandItem(
                    brand = brand,
                    brandToken = token,
                    urlFactory = urlFactory,
                    showSubtitle = showSubtitle,
                    lastOrderDates = brandLastOrderDates,
                    newProductsCounts = newProductsCounts,
                ).copy(lastActivityAtMillis = timestamp),
                timestampMillis = timestamp,
            )
        }

        // Single consolidated list: recent searches and brands merged, sorted by recency, with
        // ensureBrandPlacement guaranteeing brand visibility in the first slots. Pass the full
        // sorted list (not a pre-truncated one) so brands newer-than-cutoff are still promoted
        // into the first slots before the maxResults truncation that ensureBrandPlacement applies.
        val sortedItems = (searchItems + brandItems)
            .sortedByDescending { it.timestampMillis }
            .map { it.item }
        val items = ensureBrandPlacement(sortedItems, maxResults)

        return EmptyStateSuggestionGroups(
            mainItems = items,
        )
    }

    private data class TimestampedItem(
        val item: SearchSuggestionItem,
        val timestampMillis: Long,
    )

    /**
     * Ensures at least [MIN_BRANDS_IN_FIRST_SLOTS] brands appear in the first [FIRST_SLOTS_COUNT] slots
     * of the consolidated, recency-sorted list where searches and brands are interleaved.
     *
     * The window is bounded by [maxResults] as well as [FIRST_SLOTS_COUNT], since anything past
     * [maxResults] is truncated away — for override segments where [maxResults] < [FIRST_SLOTS_COUNT]
     * this prevents counting (or placing) brands in slots that never get returned.
     */
    private fun ensureBrandPlacement(
        items: List<SearchSuggestionItem>,
        maxResults: Int,
    ): List<SearchSuggestionItem> {
        val result = items.toMutableList()
        val slotWindow = minOf(FIRST_SLOTS_COUNT, maxResults)
        val brandsInFirstSlots = result.take(slotWindow).count { it.isBrandItem() }

        if (brandsInFirstSlots >= MIN_BRANDS_IN_FIRST_SLOTS) {
            return result.take(maxResults)
        }

        // Collect all brands from the list that we can use
        val allBrandsInResult = result.filter { it.isBrandItem() }
        val brandsToPlace = allBrandsInResult.take(MIN_BRANDS_IN_FIRST_SLOTS)

        if (brandsToPlace.size < MIN_BRANDS_IN_FIRST_SLOTS) {
            return result.take(maxResults)
        }

        for (brand in brandsToPlace) {
            result.remove(brand)
        }

        val insertPosition = (slotWindow - brandsToPlace.size).coerceIn(0, result.size)

        result.addAll(insertPosition, brandsToPlace)

        return result.take(maxResults)
    }

    private fun SearchSuggestionItem.isBrandItem(): Boolean = variant == ItemVariant.RECENT_BRAND

    private fun createRecentSearchItem(
        query: String,
        urlFactory: UrlFactory,
    ): SearchSuggestionItem {
        return SearchSuggestionItem(
            variant = ItemVariant.RECENT_SEARCH,
            text = createTextElement(query),
            actions = listOf(
                Action(
                    NavigateAction(
                        link = urlFactory.searchPageUrl(
                            query = query,
                            disableSpellCheck = false,
                            refType = SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES,
                        ).getRelative(),
                    ),
                ),
            ),
            dismissRequest = DismissSearchSuggestionRequest(
                dismissSearch = DismissSearchSuggestionRequest.DismissRecentSearch(
                    query = query,
                ),
            ),
            eventId = query,
        )
    }

    private fun createBrandItem(
        brand: LayoutBrand,
        brandToken: Token<BRAND>,
        urlFactory: UrlFactory,
        showSubtitle: Boolean,
        lastOrderDates: BrandLastOrderDates,
        newProductsCounts: BrandNewProductsCounts,
    ): SearchSuggestionItem {
        val brandTokenString = brand.token!!
        val brandName = brand.name!!

        return SearchSuggestionItem(
            variant = ItemVariant.RECENT_BRAND,
            image = brand.profileImage?.url?.let { url ->
                SDUIImageFactory.createSDUIImage(
                    url = url,
                    altText = "",
                    cornerRadius = Radius.RADIUS_PILL,
                )
            },
            text = createTextElement(brandName),
            metadata = if (showSubtitle) {
                brandSubtitleBuilder.buildMetadata(
                    brand = brand,
                    brandToken = brandToken,
                    lastOrderDates = lastOrderDates,
                    newProductsCounts = newProductsCounts,
                    heterogeneous = true,
                )
            } else {
                null
            },
            actions = listOf(
                Action(
                    NavigateAction(
                        link = urlFactory.brandPage(
                            brandToken = brandTokenString,
                            refType = SearchRequestReferrerType.SUGGESTIONS_RECENT_BRANDS,
                        ).getRelative(),
                    ),
                ),
            ),
            dismissRequest = DismissSearchSuggestionRequest(
                dismissBrand = DismissRecentBrand(
                    brandToken = brandTokenString,
                ),
            ),
            eventId = brandTokenString,
            surfaceToken = SearchRequestReferrerType.SUGGESTIONS_RECENT_BRANDS,
        )
    }

    private fun createTextElement(content: String): SDUIText = SDUITextFactory.createSDUIText(
        content = content,
        type = TextStyleType.PARAGRAPH,
        maxLines = 1,
    )

    private fun getMaxResultsForPlatform(platform: Platform): Int {
        return when (platform) {
            Platform.APP -> settings.get(SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_MOBILE)
            Platform.WEB, Platform.WEB_MOBILE, Platform.WEB_DESKTOP, Platform.PLATFORM_UNKNOWN ->
                settings.get(SEARCH_SUGGESTIONS_EMPTY_STATE_MAX_RESULTS_WEB)
        }
    }

    companion object {
        /** Number of first slots to check for brand presence */
        const val FIRST_SLOTS_COUNT = 8

        /** Minimum number of brands required in first slots */
        const val MIN_BRANDS_IN_FIRST_SLOTS = 2
    }
}
