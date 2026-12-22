package com.faire.seo

import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineConfigOverride
import com.faire.core.cache.CaffeineProvider
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.localization.LocaleKey
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.SearchProductsCatNavFilterSectionsResponse
import com.faire.proto.data.TaxonomyType
import com.faire.search.ProductsCatNavClient
import com.faire.search.SearchBrandsClient
import com.faire.search.SearchProductsClient
import com.faire.search.SearchQueryProcessingClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SearchFilterKeys.SORTING_KEY_PREFIX
import com.faire.search.filters.SearchFilterKeys.SORTING_NEWEST_KEY
import com.faire.search.filters.SearchFilterKeys.TAXONOMY_TYPE_KEY_PREFIX
import com.faire.search.filters.SupportedCatNavFilterKey
import com.faire.search.filters.SupportedCatNavFilterKey.SortingFilterkey
import com.faire.search.filters.SupportedCatNavFilterKey.TaxonomyTypeFilterKey
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.SEO)
internal class SearchBannersFilterSectionCacheTest {
    private val pathIdentifier = "Jewelry|Rings"
    private val retailerToken: Token<RETAILER> = "r_123".toToken()

    /**
     * Records the [filterKey] string carried by every filter key the factory hands out so that
     * matchers and assertions can avoid accessing methods on the mock directly during mockk's
     * verify phase (which forbids dispatching to other mocks).
     */
    private val filterKeyValues = mutableMapOf<SupportedCatNavFilterKey, String>()
    private val recordedCatNavCalls = mutableListOf<CatNavCall>()

    private lateinit var retailerTokenProvider: ActionScopedOptional<RetailerToken>
    private lateinit var localeKeyProvider: ActionScoped<LocaleKey>
    private lateinit var userSessionCurrencyProvider: UserSessionCurrencyProvider
    private lateinit var catNavClient: ProductsCatNavClient
    private lateinit var catNavFilterFactory: SupportedCatNavFilterKeyFactory
    private lateinit var searchBrandsClient: SearchBrandsClient
    private lateinit var searchProductsClient: SearchProductsClient
    private lateinit var searchQueryProcessingClient: SearchQueryProcessingClient
    private lateinit var navigationTreeService: NavigationTreeService
    private lateinit var categoryTree: CategoryTree
    private lateinit var cache: SearchBannersFilterSectionCache

    @BeforeEach
    fun setUp() {
        retailerTokenProvider = mockk()
        every { retailerTokenProvider.getIfInScope() } returns RetailerToken(retailerToken)

        localeKeyProvider = mockk()
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH

        userSessionCurrencyProvider = mockk()
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.USD

        catNavClient = mockk()
        catNavFilterFactory = mockk()
        every { catNavFilterFactory.sortBy(SORTING_NEWEST_KEY) } answers {
            buildSortingFilterKey("$SORTING_KEY_PREFIX$SORTING_NEWEST_KEY")
        }
        every { catNavFilterFactory.withTaxonomyType(any()) } answers {
            val taxonomyType = firstArg<TaxonomyType>()
            buildTaxonomyTypeFilterKey("$TAXONOMY_TYPE_KEY_PREFIX${taxonomyType.name}")
        }

        searchBrandsClient = mockk()
        searchProductsClient = mockk()
        searchQueryProcessingClient = mockk()

        categoryTree = mockk()
        every { categoryTree.hasPathIdentifier(any()) } returns true

        navigationTreeService = mockk()
        every {
            navigationTreeService.getTree(retailerToken = any(), localeKey = any())
        } returns categoryTree

        cache = SearchBannersFilterSectionCache(
            caffeineProvider = FakeCaffeineProvider(),
            retailerTokenProvider = retailerTokenProvider,
            localeKeyProvider = localeKeyProvider,
            userSessionCurrencyProvider = userSessionCurrencyProvider,
            catNavClient = catNavClient,
            catNavFilterFactory = catNavFilterFactory,
            searchBrandsClient = searchBrandsClient,
            searchProductsClient = searchProductsClient,
            searchQueryProcessingClient = searchQueryProcessingClient,
            navigationTreeService = navigationTreeService,
        )
    }

    private fun buildSortingFilterKey(filterKey: String): SortingFilterkey {
        val mock = mockk<SortingFilterkey>()
        every { mock.filterKey } returns filterKey
        filterKeyValues[mock] = filterKey
        return mock
    }

    private fun buildTaxonomyTypeFilterKey(filterKey: String): TaxonomyTypeFilterKey {
        val mock = mockk<TaxonomyTypeFilterKey>()
        every { mock.filterKey } returns filterKey
        filterKeyValues[mock] = filterKey
        return mock
    }

    @Test
    fun `returns count from filter section option when present`() {
        givenTaxonomyTypeSection(
            "DIAMOND_RING" to 42L,
            "WEDDING_BAND" to 17L,
        )

        val count = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )

        assertThat(count).isEqualTo(42L)
        // Only the cached taxonomy section call should fire; the fallback (which carries a
        // taxonomy_type filter key) must not.
        assertThat(fallbackCatNavCalls()).isEmpty()
    }

    @Test
    fun `falls back to cat-nav when taxonomy section is absent`() {
        givenTaxonomyTypeSectionResponse(filterSection = null)
        givenFallbackCatNavCount(groupName = "DIAMOND_RING", count = 7L)

        val count = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )

        assertThat(count).isEqualTo(7L)
        val fallback = singleFallbackCall()
        assertThat(filterKeyStrings(fallback.filterKeys))
            .containsExactly("${TAXONOMY_TYPE_KEY_PREFIX}DIAMOND_RING")
        assertThat(fallback.returnOnlyNewProducts).isFalse()
    }

    @Test
    fun `falls back to cat-nav when filter section is present but missing the requested group`() {
        givenTaxonomyTypeSection(
            "WEDDING_BAND" to 12L,
            "TENNIS_BRACELET" to 22L,
        )
        givenFallbackCatNavCount(groupName = "DIAMOND_RING", count = 3L)

        val count = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )

        assertThat(count).isEqualTo(3L)
        val fallback = singleFallbackCall()
        assertThat(filterKeyStrings(fallback.filterKeys))
            .containsExactly("${TAXONOMY_TYPE_KEY_PREFIX}DIAMOND_RING")
    }

    @Test
    fun `returns zero when fallback cat-nav response has null totalProductsCount`() {
        givenTaxonomyTypeSectionResponse(filterSection = null)
        givenFallbackCatNavCount(groupName = "DIAMOND_RING", count = null)

        val count = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )

        assertThat(count).isEqualTo(0L)
    }

    @Test
    fun `propagates cat-nav failures from the fallback path`() {
        givenTaxonomyTypeSectionResponse(filterSection = null)
        every {
            catNavClient.getProductsCatNavFilterSections(
                categoryPathIdentifier = any(),
                retailerToken = any(),
                paginationData = any(),
                filterKeys = match { keys -> keys.any { it is TaxonomyTypeFilterKey } },
                returnOnlyNewProducts = any(),
                filtersToReturn = any(),
                internalFilterKeys = any(),
            )
        } throws RuntimeException("cat-nav failure")

        assertThatThrownBy {
            cache.getProductCountForTaxonomyType(
                pathIdentifier = pathIdentifier,
                groupName = "DIAMOND_RING",
            )
        }
            .isInstanceOf(RuntimeException::class.java)
            .hasMessage("cat-nav failure")
    }

    @Test
    fun `caches fallback cat-nav count between calls with the same key`() {
        givenTaxonomyTypeSectionResponse(filterSection = null)
        givenFallbackCatNavCount(groupName = "DIAMOND_RING", count = 9L)

        repeat(3) {
            cache.getProductCountForTaxonomyType(
                pathIdentifier = pathIdentifier,
                groupName = "DIAMOND_RING",
            )
        }

        assertThat(fallbackCatNavCalls()).hasSize(1)
    }

    @Test
    fun `caches fallback count separately per groupName`() {
        givenTaxonomyTypeSectionResponse(filterSection = null)
        givenFallbackCatNavCount(groupName = "DIAMOND_RING", count = 9L)
        givenFallbackCatNavCount(groupName = "WEDDING_BAND", count = 4L)

        val diamondCount = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )
        val weddingCount = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "WEDDING_BAND",
        )

        assertThat(diamondCount).isEqualTo(9L)
        assertThat(weddingCount).isEqualTo(4L)
        val fallbackKeyStrings = fallbackCatNavCalls()
            .flatMap { filterKeyStrings(it.filterKeys) }
            .toSet()
        assertThat(fallbackKeyStrings).contains(
            "${TAXONOMY_TYPE_KEY_PREFIX}DIAMOND_RING",
            "${TAXONOMY_TYPE_KEY_PREFIX}WEDDING_BAND",
        )
    }

    @Test
    fun `fallback request issues a single page-1 size-1 cat-nav call with the taxonomy filter`() {
        givenTaxonomyTypeSectionResponse(filterSection = null)
        givenFallbackCatNavCount(groupName = "DIAMOND_RING", count = 5L)

        cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )

        val fallback = singleFallbackCall()
        assertThat(fallback.categoryPathIdentifier).isEqualTo(pathIdentifier)
        assertThat(fallback.retailerToken).isEqualTo(retailerToken)
        assertThat(fallback.paginationData).isEqualTo(RequestPaginationData(pageNumber = 1L, pageSize = 1L))
        assertThat(fallback.returnOnlyNewProducts).isFalse()
        assertThat(filterKeyStrings(fallback.filterKeys))
            .containsExactly("${TAXONOMY_TYPE_KEY_PREFIX}DIAMOND_RING")
        // The fallback only needs totalProductsCount, so it narrows filtersToReturn to TAXONOMY_TYPE
        // rather than letting the search service compute every CatNav filter-section wrapper.
        assertThat(fallback.filtersToReturn).containsExactly(FilterSection.FieldName.TAXONOMY_TYPE)
    }

    @Test
    fun `new-product-category-page passes SORTING_NEWEST and returnOnlyNewProducts flags to fallback`() {
        givenTaxonomyTypeSectionResponse(filterSection = null, isNewProductCategoryPage = true)
        givenFallbackCatNavCount(
            groupName = "DIAMOND_RING",
            count = 11L,
            isNewProductCategoryPage = true,
        )

        val count = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
            isNewProductCategoryPage = true,
        )

        assertThat(count).isEqualTo(11L)
        val fallback = singleFallbackCall()
        assertThat(fallback.returnOnlyNewProducts).isTrue()
        assertThat(filterKeyStrings(fallback.filterKeys))
            .containsExactlyInAnyOrder(
                "$SORTING_KEY_PREFIX$SORTING_NEWEST_KEY",
                "${TAXONOMY_TYPE_KEY_PREFIX}DIAMOND_RING",
            )
    }

    @Test
    fun `falls back without retailer token when not in action scope`() {
        every { retailerTokenProvider.getIfInScope() } returns null
        givenTaxonomyTypeSectionResponse(filterSection = null, retailerToken = null)
        givenFallbackCatNavCount(groupName = "DIAMOND_RING", count = 6L, retailerToken = null)

        val count = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )

        assertThat(count).isEqualTo(6L)
        val fallback = singleFallbackCall()
        assertThat(fallback.retailerToken).isNull()
    }

    @Test
    fun `returns zero without rpcing to search when path identifier is not in the category tree`() {
        every { categoryTree.hasPathIdentifier(pathIdentifier) } returns false

        val count = cache.getProductCountForTaxonomyType(
            pathIdentifier = pathIdentifier,
            groupName = "DIAMOND_RING",
        )

        assertThat(count).isEqualTo(0L)
        assertThat(capturedCatNavCalls()).isEmpty()
    }

    @Test
    fun `returns null taxonomy filter section without rpcing to search when path identifier is not in the category tree`() {
        every { categoryTree.hasPathIdentifier(pathIdentifier) } returns false

        val filterSection = cache.getProductFirstTaxonomyTypeFilterSection(pathIdentifier = pathIdentifier)

        assertThat(filterSection).isNull()
        assertThat(capturedCatNavCalls()).isEmpty()
    }

    private data class CatNavCall(
        val categoryPathIdentifier: String,
        val retailerToken: Token<*>?,
        val paginationData: RequestPaginationData?,
        val filterKeys: List<SupportedCatNavFilterKey>,
        val returnOnlyNewProducts: Boolean,
        val filtersToReturn: List<FilterSection.FieldName>,
    )

    private fun capturedCatNavCalls(): List<CatNavCall> = recordedCatNavCalls.toList()

    /** Fallback calls carry a taxonomy_type filter key; section-cache calls do not. */
    private fun fallbackCatNavCalls(): List<CatNavCall> {
        return capturedCatNavCalls().filter { call ->
            call.filterKeys.any { it is TaxonomyTypeFilterKey }
        }
    }

    private fun singleFallbackCall(): CatNavCall {
        val fallbackCalls = fallbackCatNavCalls()
        assertThat(fallbackCalls).hasSize(1)
        return fallbackCalls.single()
    }

    private fun filterKeyStrings(keys: List<SupportedCatNavFilterKey>): List<String> {
        return keys.map { filterKeyValues[it] ?: error("unexpected non-stub filter key in test") }
    }

    private fun givenTaxonomyTypeSection(vararg keyToCount: Pair<String, Long>) {
        val options = keyToCount.map { (group, count) ->
            FilterOption(
                key = "$TAXONOMY_TYPE_KEY_PREFIX$group",
                displayName = group,
                resultsCount = count,
                isSelected = false,
            )
        }
        givenTaxonomyTypeSectionResponse(
            filterSection = FilterSection(
                fieldName = FilterSection.FieldName.TAXONOMY_TYPE,
                options = options,
            ),
        )
    }

    private fun givenTaxonomyTypeSectionResponse(
        filterSection: FilterSection?,
        isNewProductCategoryPage: Boolean = false,
        retailerToken: Token<RETAILER>? = this.retailerToken,
    ) {
        every {
            catNavClient.getProductsCatNavFilterSections(
                categoryPathIdentifier = pathIdentifier,
                retailerToken = retailerToken,
                paginationData = any(),
                // The section-cache call carries no taxonomy_type filter key (just an optional sort).
                filterKeys = match { keys -> keys.none { it is TaxonomyTypeFilterKey } },
                returnOnlyNewProducts = isNewProductCategoryPage,
                filtersToReturn = listOf(FilterSection.FieldName.TAXONOMY_TYPE),
                internalFilterKeys = any(),
            )
        } answers {
            recordedCatNavCalls += toCatNavCall(args)
            SearchProductsCatNavFilterSectionsResponse(
                filterSections = listOfNotNull(filterSection),
                totalProductsCount = null,
            )
        }
    }

    private fun givenFallbackCatNavCount(
        groupName: String,
        count: Long?,
        isNewProductCategoryPage: Boolean = false,
        retailerToken: Token<RETAILER>? = this.retailerToken,
    ) {
        every {
            catNavClient.getProductsCatNavFilterSections(
                categoryPathIdentifier = pathIdentifier,
                retailerToken = retailerToken,
                paginationData = any(),
                filterKeys = match { keys -> keys.any { filterKeyValues[it] == "$TAXONOMY_TYPE_KEY_PREFIX$groupName" } },
                returnOnlyNewProducts = isNewProductCategoryPage,
                filtersToReturn = listOf(FilterSection.FieldName.TAXONOMY_TYPE),
                internalFilterKeys = any(),
            )
        } answers {
            recordedCatNavCalls += toCatNavCall(args)
            SearchProductsCatNavFilterSectionsResponse(
                filterSections = listOf(),
                totalProductsCount = count,
            )
        }
    }

    private fun toCatNavCall(args: List<Any?>): CatNavCall {
        return CatNavCall(
            categoryPathIdentifier = args[0] as String,
            retailerToken = args[1] as Token<*>?,
            paginationData = args[2] as RequestPaginationData?,
            filterKeys = (args[3] as List<*>).map { it as SupportedCatNavFilterKey },
            returnOnlyNewProducts = args[4] as Boolean,
            filtersToReturn = (args[5] as List<*>).map { it as FilterSection.FieldName },
        )
    }

    private class FakeCaffeineProvider : CaffeineProvider {
        override fun <K : Any, V : Any> getWithRedisCaching(
            expireAfter: Duration,
            cacheName: String,
            keyTypeLiteral: TypeLiteral<K>,
            valueTypeLiteral: TypeLiteral<V>,
            batchLoadFunction: (Set<K>) -> Map<K, V>,
            maximumSize: Long,
            configOverride: CaffeineConfigOverride<K, V>,
            shouldNotCoordinateAcrossRegions: Boolean,
            serializerPerformanceMode: CacheSerializationPerformance,
            productArea: ProductArea,
        ): LoadingCache<K, V> {
            return Caffeine.newBuilder()
                .maximumSize(maximumSize)
                .executor(Runnable::run)
                .build { key -> batchLoadFunction(setOf(key))[key] }
        }
    }
}
