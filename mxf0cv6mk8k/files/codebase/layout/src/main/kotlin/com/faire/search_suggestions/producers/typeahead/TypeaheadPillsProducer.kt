package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.mapToSet
import com.faire.core.session.CurrentUser
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY
import com.faire.layout.LayoutSearchSuggestionSettings.SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD
import com.faire.layout.brandPage
import com.faire.layout.searchPageUrl
import com.faire.layout.server_driven_ui_converters.utils.SDUIImageFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIQueryHighlightedTextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIQueryHighlightedTextFactory.EmphasisTarget.NON_MATCHED_QUERY
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Radius
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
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
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

/**
 * Groups of typeahead suggestion items split into main suggestions and brand suggestions.
 *
 * When grouped (split mode): [mainItems] holds recent searches and query suggestions, [brandItems]
 * holds brands and is rendered in a separate component with a "Brands" header.
 *
 * When unified (heterogeneous mode, gated by [TYPEAHEAD_HETEROGENEOUS_RANKING_261116]) and
 * SageMaker scoring succeeds: [mainItems] holds the merged list ordered by the typeahead
 * SageMaker ranker and [brandItems] is empty. When scoring fails, [mainItems] is
 * control order flattened into one list (recents, then leftover query slots, then brands)
 * and [brandItems] stays empty so there is still no Brands header.
 *
 * [rankerScores] is set only when SageMaker scoring succeeded. Empty on skip or failure so
 * impressions.ranker_score is not QCQ cosine. Keyed by [SuggestionCandidateKey] rather than
 * the rendered item, whose proto equality shifts with display enrichment.
 */
internal data class TypeaheadSuggestionGroups(
    val mainItems: List<SearchSuggestionItem>,
    val brandItems: List<SearchSuggestionItem>,
    val newProductsCounts: BrandNewProductsCounts = BrandNewProductsCounts(mapOf()),
    val showR2BBanner: Boolean = false,
    val rankerScores: Map<SuggestionCandidateKey, Double> = mapOf(),
)

/**
 * Producer that assembles all typeahead suggestion items from the collected data.
 * Depends on all other typeahead producers.
 *
 * Two output modes:
 * - **Split** (default): recent searches and query suggestions in [TypeaheadSuggestionGroups.mainItems],
 *   brands in [TypeaheadSuggestionGroups.brandItems] for separate-component rendering with a
 *   "Brands" header.
 * - **Unified** (when [TYPEAHEAD_HETEROGENEOUS_RANKING_261116] is on): all retrieved candidates are
 *   scored by SageMaker and merged into [mainItems] by descending score (up to maxResults), [brandItems]
 *   empty so the layout fetcher renders one component. Per-type ceilings then drop excess recents,
 *   query suggestions, and brands inside that cut without backfilling. If SageMaker fails,
 *   [mainItems] is still one list but in control order (capped recents, then queries, then brands).
 */
@Singleton
internal class TypeaheadPillsProducer @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val settings: Settings,
    private val brandSubtitleBuilder: BrandSubtitleBuilder,
    private val recentSearchSubtitleBuilder: RecentSearchSubtitleBuilder,
    private val suggestionRankingService: SuggestionRankingService,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData?,
        query: String,
        platform: Platform,
        @TypeaheadRequestId requestId: String,
        recentSearches: TypeaheadRecentSearchesResult,
        brandSuggestions: TypeaheadBrandSuggestions,
        brands: Map<Token<BRAND>, LayoutBrand>,
        @TypeaheadQuerySuggestions querySuggestions: List<String>,
        newProductsCounts: BrandNewProductsCounts,
        brandLastOrderDates: BrandLastOrderDates,
        brandCartEngagement: BrandCartEngagement,
    ): TypeaheadSuggestionGroups {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val showSubtitle = retailerSessionData?.let {
            BrandMetadataGate.isEnabled(settings, it, recordAssignment = true)
        } ?: false
        // Deliberately excludes HeterogeneousRankingGate: the engagement sort and short-query cap
        // below are specific to the metadata experiment, so the ranking XP must not also change
        // brand ordering or how many brands are selected as candidates.
        val metadataSettingsEnabled = retailerSessionData?.let {
            BrandMetadataGate.settingsEnabled(settings, it, recordAssignment = false)
        } ?: false
        val isHeterogeneous = HeterogeneousRankingGate.isEnabled(
            settings,
            retailerSessionData,
            recordAssignment = true,
        )
        val showRecentSearchSubtitle = isHeterogeneous && settings.get(SEARCH_SUGGESTIONS_RECENT_SEARCH_SUBTITLE_261116)
        val shadowLogScore = retailerSessionData != null &&
            settings.get(retailerSessionData, SHADOW_LOG_SCORE_260526)
        // Web composes the full list and caps it per viewport in the layout fetcher instead.
        val independentBrandCap = platform == Platform.APP &&
            IndependentBrandCapGate.isEnabled(settings, retailerSessionData)
        val maxResults = TypeaheadMaxResultsResolver.forPlatform(settings, platform, isHeterogeneous)
        val language = (localeKeyProvider.getIfInScope() ?: LocaleKey.ENGLISH).language

        // Sort brands by engagement when treatment is enabled; preserve original
        // upstream ordering as a stable tiebreaker within the same engagement tier.
        val suggestedBrandTokens = if (metadataSettingsEnabled) {
            val originalOrder = brands.keys.withIndex().associate { (i, k) -> k to i }
            brands.keys.sortedWith(
                BrandCartEngagement.engagementComparator(brandLastOrderDates, brandCartEngagement, originalOrder),
            )
        } else {
            brands.keys.toList()
        }

        val recentSearchSet = recentSearches.displayRecentSearches.mapToSet { it.searchTerm }
        val filteredQuerySuggestions = querySuggestions.filterNot { it in recentSearchSet }

        val suggestedBrands = suggestedBrandTokens.map { it to brands.getValue(it) }

        val maxBrandsInResults = if (metadataSettingsEnabled &&
            query.length < settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_SHORT_QUERY_LENGTH_THRESHOLD)
        ) {
            settings.get(SEARCH_SUGGESTIONS_TYPEAHEAD_MAX_BRANDS_SHORT_QUERY)
        } else {
            MAX_BRANDS_IN_RESULTS
        }
        val brandItems = suggestedBrands.take(maxBrandsInResults).map { (brandToken, brand) ->
            createBrandItem(
                brand = brand,
                brandToken = brandToken,
                query = query,
                urlFactory = urlFactory,
                showSubtitle = showSubtitle,
                lastOrderDates = brandLastOrderDates,
                newProductsCounts = newProductsCounts,
                heterogeneous = isHeterogeneous,
            )
        }
        val retrievedBrands = brandSuggestions.retrievedBrands
        val displayedBrandItemsByToken = brandItems.associateBy { it.eventId }
        // Kept in brand-quality order. Reuses the displayed pill where one exists; the rest are built
        // subtitle-less, because a subtitle costs a category lookup and only the winners render one.
        val retrievedBrandItems = retrievedBrands.map { (brandToken, brand) ->
            displayedBrandItemsByToken[brandToken.id] ?: createBrandItem(
                brand = brand,
                brandToken = brandToken,
                query = query,
                urlFactory = urlFactory,
                showSubtitle = false,
                lastOrderDates = brandLastOrderDates,
                newProductsCounts = newProductsCounts,
                heterogeneous = isHeterogeneous,
            )
        }

        val recentSearchItems = recentSearches.displayRecentSearches
            .map { recentSearch -> createRecentSearchItem(recentSearch, query, urlFactory, showRecentSearchSubtitle) }
        val retrievedRecentSearchItems = recentSearches.retrievedRecentSearches.map { recentSearch ->
            createRecentSearchItem(recentSearch, query, urlFactory, showRecentSearchSubtitle)
        }

        // Brand names by token, so selection never recovers them from rendered highlighted segments.
        val brandNameByEventId: Map<String, String> =
            retrievedBrands.entries.associate { (token, brand) -> token.id to brand.name!! }

        val groups = buildTypeaheadGroups(
            query = query,
            urlFactory = urlFactory,
            recentSearchItems = recentSearchItems,
            retrievedRecentSearchItems = retrievedRecentSearchItems,
            brandItems = brandItems,
            retrievedBrandItems = retrievedBrandItems,
            brandNameByEventId = brandNameByEventId,
            filteredQuerySuggestions = filteredQuerySuggestions,
            maxResults = maxResults,
            newProductsCounts = newProductsCounts,
            isHeterogeneous = isHeterogeneous,
            shadowLogScore = shadowLogScore,
            language = language,
            requestId = requestId,
            independentBrandCap = independentBrandCap,
        )
        // Last, so the category lookup is spent on brands that render rather than on the whole pool.
        return groups.copy(
            mainItems = withBrandSubtitles(
                items = groups.mainItems,
                retrievedBrands = retrievedBrands,
                showSubtitle = showSubtitle,
                lastOrderDates = brandLastOrderDates,
                newProductsCounts = newProductsCounts,
                heterogeneous = isHeterogeneous,
            ),
        )
    }

    /**
     * Subtitles a brand that won a slot but was built without one. With no last-order date the builder
     * falls back to category, which is less personal but beats a blank pill.
     */
    private fun withBrandSubtitles(
        items: List<SearchSuggestionItem>,
        retrievedBrands: Map<Token<BRAND>, LayoutBrand>,
        showSubtitle: Boolean,
        lastOrderDates: BrandLastOrderDates,
        newProductsCounts: BrandNewProductsCounts,
        heterogeneous: Boolean,
    ): List<SearchSuggestionItem> {
        if (!showSubtitle) return items
        val brandsByEventId = retrievedBrands.entries.associate { (token, brand) -> token.id to (token to brand) }
        return items.map { item ->
            if (item.variant != ItemVariant.RECENT_BRAND || item.metadata != null) return@map item
            val (token, brand) = brandsByEventId[item.eventId] ?: return@map item
            item.copy(
                metadata = brandSubtitleBuilder.buildMetadata(
                    brand = brand,
                    brandToken = token,
                    lastOrderDates = lastOrderDates,
                    newProductsCounts = newProductsCounts,
                    heterogeneous = heterogeneous,
                ),
            )
        }
    }

    private fun buildTypeaheadGroups(
        query: String,
        urlFactory: UrlFactory,
        recentSearchItems: List<SearchSuggestionItem>,
        retrievedRecentSearchItems: List<SearchSuggestionItem>,
        brandItems: List<SearchSuggestionItem>,
        retrievedBrandItems: List<SearchSuggestionItem>,
        brandNameByEventId: Map<String, String>,
        filteredQuerySuggestions: List<String>,
        maxResults: Int,
        newProductsCounts: BrandNewProductsCounts,
        isHeterogeneous: Boolean,
        shadowLogScore: Boolean,
        language: Language,
        requestId: String,
        independentBrandCap: Boolean,
    ): TypeaheadSuggestionGroups {
        val cappedBrands = brandItems.take(MAX_BRANDS_IN_RESULTS)
        val cappedRecent = recentSearchItems.take(MAX_RECENT_SEARCHES_IN_RESULTS)
        val querySlotsAvailable = TypeaheadQuerySlotResolver.resolve(
            selectedRecentCount = cappedRecent.size,
            selectedBrandCount = cappedBrands.size,
            maxResults = maxResults,
            independentBrandCap = independentBrandCap,
        )
        fun querySuggestionItem(text: String): SearchSuggestionItem = createQuerySuggestionItem(text, query, urlFactory)
        val displayQuerySuggestionItems = filteredQuerySuggestions
            .take(querySlotsAvailable.coerceAtLeast(0))
            .map { querySuggestionItem(it) }
        val overflowQuerySuggestionItems = filteredQuerySuggestions
            .drop(displayQuerySuggestionItems.size)
            .map { querySuggestionItem(it) }

        // One row per key: a repeated suggestion's second row scores the same and cannot be told
        // apart offline.
        val candidates = (
            retrievedRecentSearchItems + retrievedBrandItems +
                displayQuerySuggestionItems + overflowQuerySuggestionItems
            )
            .distinctBy { it.candidateKey() }
            .map { toCandidate(it, brandNameByEventId) }

        val shouldScore = isHeterogeneous || shadowLogScore
        val ranking = if (shouldScore && candidates.isNotEmpty()) {
            suggestionRankingService.rankCandidates(
                candidates = candidates.map { it.item },
                prefix = query,
                language = language,
                requestId = requestId,
                dedupeKeys = candidates
                    .filterNot { isHeterogeneous && it.isBrand }
                    .associate { it.key to it.dedupeKey },
            )
        } else {
            SuggestionRankingResult.EMPTY_SUCCESS
        }
        val rankerScores = if (ranking.succeeded) ranking.scores else mapOf()
        val postRankingTypeCaps = if (isHeterogeneous && ranking.succeeded) {
            TypeaheadHeteroPostRankingTypeCaps(
                recentSearchCap = settings.get(TYPEAHEAD_HETERO_POST_RANKING_RECENT_SEARCH_CAP).coerceAtLeast(0),
                querySuggestionCap = settings.get(TYPEAHEAD_HETERO_POST_RANKING_QUERY_SUGGESTION_CAP).coerceAtLeast(0),
                brandCap = settings.get(TYPEAHEAD_HETERO_POST_RANKING_BRAND_CAP).coerceAtLeast(0),
            )
        } else {
            null
        }

        val selection = when {
            isHeterogeneous && ranking.succeeded -> TypeaheadSelectionPolicy.Heterogeneous.select(
                recents = cappedRecent,
                brands = cappedBrands,
                queries = displayQuerySuggestionItems,
                retrieved = candidates,
                maxResults = maxResults,
                scores = rankerScores,
                postRankingTypeCaps = postRankingTypeCaps,
            )
            isHeterogeneous -> TypeaheadSelectionPolicy.FlattenedControl.select(
                recents = cappedRecent,
                brands = cappedBrands,
                queries = displayQuerySuggestionItems,
                retrieved = candidates,
                maxResults = maxResults,
                scores = rankerScores,
            )
            else -> TypeaheadSelectionPolicy.Legacy.select(
                recents = cappedRecent,
                brands = cappedBrands,
                queries = displayQuerySuggestionItems,
                retrieved = candidates,
                maxResults = maxResults,
                scores = rankerScores,
            )
        }
        // Fall back to the raw query as the sole suggestion, matching V2 behavior.
        val mainItems = if (selection.needsRawQueryFallback) {
            listOf(createQuerySuggestionItem(query, query, urlFactory))
        } else {
            selection.mainItems
        }
        val returnedBrandItems = selection.brandItems

        val totalSuggestions = mainItems.size + returnedBrandItems.size
        val showR2BBanner = query.isNotBlank() && totalSuggestions < R2B_BANNER_SUGGESTION_THRESHOLD

        return TypeaheadSuggestionGroups(
            mainItems = mainItems,
            brandItems = returnedBrandItems,
            newProductsCounts = newProductsCounts,
            showR2BBanner = showR2BBanner,
            rankerScores = rankerScores,
        )
    }

    /** Only brands need a lookup: every other variant's eventId is already the raw text. */
    private fun toCandidate(
        item: SearchSuggestionItem,
        brandNameByEventId: Map<String, String>,
    ): TypeaheadCandidate {
        val eventId = item.eventId.orEmpty()
        val text = if (item.variant == ItemVariant.RECENT_BRAND) {
            brandNameByEventId[eventId] ?: eventId
        } else {
            eventId
        }
        return TypeaheadCandidate.of(item, text)
    }

    private fun createRecentSearchItem(
        recentSearch: RecentSearchWithTimestamp,
        typedQuery: String,
        urlFactory: UrlFactory,
        showSubtitle: Boolean,
    ): SearchSuggestionItem {
        val searchQuery = recentSearch.searchTerm
        return SearchSuggestionItem(
            variant = ItemVariant.RECENT_SEARCH,
            text = createTextElement(searchQuery, typedQuery),
            metadata = if (showSubtitle) {
                recentSearchSubtitleBuilder.buildMetadata(recentSearch.timestampMillis)
            } else {
                null
            },
            actions = listOf(
                Action(
                    NavigateAction(
                        link = urlFactory.searchPageUrl(
                            query = searchQuery,
                            disableSpellCheck = false,
                            refType = SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES,
                        ).getRelative(),
                    ),
                ),
            ),
            dismissRequest = DismissSearchSuggestionRequest(
                dismissSearch = DismissSearchSuggestionRequest.DismissRecentSearch(
                    query = searchQuery,
                ),
            ),
            eventId = searchQuery,
        )
    }

    private fun createBrandItem(
        brand: LayoutBrand,
        brandToken: Token<BRAND>,
        query: String,
        urlFactory: UrlFactory,
        showSubtitle: Boolean,
        lastOrderDates: BrandLastOrderDates,
        newProductsCounts: BrandNewProductsCounts,
        heterogeneous: Boolean,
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
            text = createTextElement(brandName, query),
            metadata = if (showSubtitle) {
                brandSubtitleBuilder.buildMetadata(
                    brand = brand,
                    brandToken = brandToken,
                    lastOrderDates = lastOrderDates,
                    newProductsCounts = newProductsCounts,
                    heterogeneous = heterogeneous,
                )
            } else {
                null
            },
            actions = listOf(
                Action(
                    NavigateAction(
                        link = urlFactory.brandPage(
                            brandToken = brandTokenString,
                            refType = SearchRequestReferrerType.SUGGESTIONS_BRANDS,
                        ).getRelative(),
                    ),
                ),
            ),
            eventId = brandTokenString,
        )
    }

    private fun createQuerySuggestionItem(
        suggestionQuery: String,
        typedQuery: String,
        urlFactory: UrlFactory,
    ): SearchSuggestionItem {
        return SearchSuggestionItem(
            variant = ItemVariant.SUGGESTED_SEARCH,
            text = createTextElement(suggestionQuery, typedQuery),
            actions = listOf(
                Action(
                    NavigateAction(
                        link = urlFactory.searchPageUrl(
                            query = suggestionQuery,
                            disableSpellCheck = false,
                            refType = SearchRequestReferrerType.SUGGESTIONS_SEARCH_QUERIES,
                        ).getRelative(),
                    ),
                ),
            ),
            eventId = suggestionQuery,
        )
    }

    private fun createTextElement(content: String, query: String): SDUIText {
        return SDUIQueryHighlightedTextFactory.createSegmentedSuggestionText(
            suggestionText = content,
            query = query,
            emphasisTarget = NON_MATCHED_QUERY,
        )
    }

    companion object {
        const val MAX_RECENT_SEARCHES_IN_RESULTS = 3
        const val MAX_BRANDS_IN_RESULTS = 5
        const val MAX_QUERY_SUGGESTIONS_IN_RESULTS = 8
        private const val R2B_BANNER_SUGGESTION_THRESHOLD = 5
    }
}
