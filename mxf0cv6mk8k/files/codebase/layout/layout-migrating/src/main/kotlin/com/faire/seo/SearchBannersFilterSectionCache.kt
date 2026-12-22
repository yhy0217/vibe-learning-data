package com.faire.seo

import com.faire.address.Country
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.events.ImpressionsRecorder
import com.faire.localization.LocaleAwareCacheKey
import com.faire.localization.LocaleKey
import com.faire.proto.data.FilterSection
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.TaxonomyType
import com.faire.search.ProductsCatNavClient
import com.faire.search.SearchBrandsClient
import com.faire.search.SearchProductsClient
import com.faire.search.SearchQueryProcessingClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.SearchSource
import com.faire.search.filters.SearchFilterKeys.NEW_BRANDS_KEY
import com.faire.search.filters.SearchFilterKeys.SORTING_NEWEST_KEY
import com.faire.search.filters.SearchFilterKeys.TAXONOMY_TYPE_KEY_PREFIX
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit
import java.time.Duration

private data class CachedBrandValueFilterSection(val brandValueFilterSection: FilterSection?)
private data class CachedTaxonomyTypeFilterSection(val taxonomyTypeFilterSection: FilterSection?)
private data class ProductOrBrandFirstCacheKey(
    val pathIdentifier: String,
    val isNewProductCategoryPage: Boolean,
    override val localeKey: LocaleKey,
    val currency: CurrencyUnit? = null,
    val country: Country? = null,
    val isBrandFirst: Boolean? = false,
) : LocaleAwareCacheKey

private data class ProductSearchCacheKey(
    val query: String,
    override val localeKey: LocaleKey,
) : LocaleAwareCacheKey

private data class ProductFirstTaxonomyTypeCacheKey(
    val pathIdentifier: String,
    val isNewProductCategoryPage: Boolean,
    val retailerToken: Token<RETAILER>?,
    override val localeKey: LocaleKey,
) : LocaleAwareCacheKey

private data class TaxonomyTypeProductCountCacheKey(
    val pathIdentifier: String,
    val groupName: String,
    val isNewProductCategoryPage: Boolean,
    val retailerToken: Token<RETAILER>?,
    override val localeKey: LocaleKey,
) : LocaleAwareCacheKey

@Singleton
@TagProductArea(ProductArea.SEO)
class SearchBannersFilterSectionCache @Inject internal constructor(
    caffeineProvider: CaffeineProvider,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val catNavClient: ProductsCatNavClient,
    private val catNavFilterFactory: SupportedCatNavFilterKeyFactory,
    private val searchBrandsClient: SearchBrandsClient,
    private val searchProductsClient: SearchProductsClient,
    private val searchQueryProcessingClient: SearchQueryProcessingClient,
    private val navigationTreeService: NavigationTreeService,
) {
    private val productFirstBrandValueFilterSectionCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(2),
        cacheName = "RealSearchBannersFilterSectionCache.productFirstBrandValueFilterSectionCache",
        valueTypeLiteral = object : TypeLiteral<CachedBrandValueFilterSection>() {},
        batchLoadFunction = ::getProductFirstBrandValueFilterSection,
        maximumSize = 30_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    private val brandFirstBrandValueFilterSectionCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(2),
        cacheName = "RealSearchBannersFilterSectionCache.brandFirstBrandValueFilterSectionCache",
        valueTypeLiteral = object : TypeLiteral<CachedBrandValueFilterSection>() {},
        batchLoadFunction = ::getBrandFirstBrandValueFilterSection,
        maximumSize = 30_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    private val productSearchBrandValueFilterSectionCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(2),
        cacheName = "RealSearchBannersFilterSectionCache.productSearchBrandValueFilterSectionCache",
        valueTypeLiteral = object : TypeLiteral<CachedBrandValueFilterSection>() {},
        batchLoadFunction = ::getProductSearchBrandValueFilterSection,
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    private val productFirstTaxonomyTypeFilterSectionCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(2),
        cacheName = "RealSearchBannersFilterSectionCache.productFirstTaxonomyTypeFilterSectionCache",
        valueTypeLiteral = object : TypeLiteral<CachedTaxonomyTypeFilterSection>() {},
        batchLoadFunction = ::getProductFirstTaxonomyTypeFilterSection,
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    private val productFirstTaxonomyTypeProductCountCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(2),
        cacheName = "RealSearchBannersFilterSectionCache.productFirstTaxonomyTypeProductCountCache",
        valueTypeLiteral = object : TypeLiteral<Long>() {},
        batchLoadFunction = ::getProductFirstTaxonomyTypeProductCount,
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    fun getProductFirstBrandValueFilterSection(
        pathIdentifier: String,
        localeKey: LocaleKey,
        isNewProductCategoryPage: Boolean,
    ): FilterSection? {
        val currency = userSessionCurrencyProvider.get()
        val cacheKey = ProductOrBrandFirstCacheKey(
            pathIdentifier = pathIdentifier,
            isNewProductCategoryPage = isNewProductCategoryPage,
            localeKey = localeKey,
            currency = currency,
        )

        return productFirstBrandValueFilterSectionCache[cacheKey]?.brandValueFilterSection
    }

    fun getBrandFirstBrandValueFilterSection(
        pathIdentifier: String,
        localeKey: LocaleKey,
        isNewProductCategoryPage: Boolean,
    ): FilterSection? {
        val currency = userSessionCurrencyProvider.get()
        val cacheKey = ProductOrBrandFirstCacheKey(
            pathIdentifier = pathIdentifier,
            isNewProductCategoryPage = isNewProductCategoryPage,
            localeKey = localeKey,
            currency = currency,
        )

        return brandFirstBrandValueFilterSectionCache[cacheKey]?.brandValueFilterSection
    }

    fun getProductSearchBrandValueFilterSection(searchQuery: String, localeKey: LocaleKey): FilterSection? {
        val cacheKey = ProductSearchCacheKey(
            searchQuery.lowercase(),
            localeKey,
        )
        return productSearchBrandValueFilterSectionCache[cacheKey]?.brandValueFilterSection
    }

    fun getProductFirstTaxonomyTypeFilterSection(
        pathIdentifier: String,
        localeKey: LocaleKey = localeKeyProvider.get(),
        isNewProductCategoryPage: Boolean = false,
    ): FilterSection? {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        if (!hasAccessToCategory(pathIdentifier, retailerToken, localeKey)) {
            return null
        }

        val cacheKey = ProductFirstTaxonomyTypeCacheKey(
            pathIdentifier = pathIdentifier,
            isNewProductCategoryPage = isNewProductCategoryPage,
            retailerToken = retailerToken,
            localeKey = localeKey,
        )

        return productFirstTaxonomyTypeFilterSectionCache[cacheKey]?.taxonomyTypeFilterSection
    }

    fun getProductCountForTaxonomyType(
        pathIdentifier: String,
        groupName: String,
        localeKey: LocaleKey = localeKeyProvider.get(),
        isNewProductCategoryPage: Boolean = false,
    ): Long {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        if (!hasAccessToCategory(pathIdentifier, retailerToken, localeKey)) {
            return 0L
        }

        val filterKey = TAXONOMY_TYPE_KEY_PREFIX + groupName
        val filterSection = getProductFirstTaxonomyTypeFilterSection(
            pathIdentifier = pathIdentifier,
            localeKey = localeKey,
            isNewProductCategoryPage = isNewProductCategoryPage,
        )
        val countFromFilterSection = filterSection?.options?.firstOrNull { it.key == filterKey }?.resultsCount
        if (countFromFilterSection != null) {
            return countFromFilterSection
        }

        // TaxonomyTypeFilterSection omits the section when fewer than 3 taxonomy options are returned, so a
        // missing section does not imply zero products for the requested type.
        val cacheKey = TaxonomyTypeProductCountCacheKey(
            pathIdentifier = pathIdentifier,
            groupName = groupName,
            isNewProductCategoryPage = isNewProductCategoryPage,
            retailerToken = retailerToken,
            localeKey = localeKey,
        )
        return productFirstTaxonomyTypeProductCountCache[cacheKey] ?: 0L
    }

    private fun getProductFirstTaxonomyTypeProductCount(
        cacheKeys: Set<TaxonomyTypeProductCountCacheKey>,
    ): Map<TaxonomyTypeProductCountCacheKey, Long> {
        return cacheKeys.associateWith { cacheKey ->
            getProductCountWithTaxonomyTypeFilter(
                pathIdentifier = cacheKey.pathIdentifier,
                groupName = cacheKey.groupName,
                isNewProductCategoryPage = cacheKey.isNewProductCategoryPage,
                retailerToken = cacheKey.retailerToken,
            )
        }
    }

    /**
     * Some path identifiers are only resolvable behind a navigation criteria (e.g. audience or geo
     * gating) that the current retailer doesn't satisfy, so they don't exist in the retailer-facing
     * category tree even though they exist in the taxonomy. Search rejects those, so check the tree
     * before RPCing rather than relying on search to reject an inaccessible path identifier.
     *
     * Called only from request-scoped entry points, never from a cache batch-load function:
     * [NavigationTreeService.getTree] reaches action-scoped providers (retailer token, locale, user
     * session) that a Caffeine batch loader is not allowed to touch.
     */
    private fun hasAccessToCategory(
        pathIdentifier: String,
        retailerToken: Token<RETAILER>?,
        localeKey: LocaleKey,
    ): Boolean {
        return navigationTreeService.getTree(retailerToken = retailerToken, localeKey = localeKey)
            .hasPathIdentifier(pathIdentifier)
    }

    private fun getProductCountWithTaxonomyTypeFilter(
        pathIdentifier: String,
        groupName: String,
        isNewProductCategoryPage: Boolean,
        retailerToken: Token<RETAILER>? = retailerTokenProvider.getIfInScope()?.token,
    ): Long {
        val filterKeys = buildList {
            if (isNewProductCategoryPage) {
                add(catNavFilterFactory.sortBy(SORTING_NEWEST_KEY))
            }
            add(catNavFilterFactory.withTaxonomyType(TaxonomyType(name = groupName)))
        }
        return catNavClient.getProductsCatNavFilterSections(
            categoryPathIdentifier = pathIdentifier,
            retailerToken = retailerToken,
            paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 1L),
            filterKeys = filterKeys,
            returnOnlyNewProducts = isNewProductCategoryPage,
            // We only need totalProductsCount; narrow filtersToReturn so the search service does not
            // build every CatNav filter-section wrapper on each cold cache miss.
            filtersToReturn = listOf(FilterSection.FieldName.TAXONOMY_TYPE),
        ).totalProductsCount ?: 0L
    }

    private fun getProductFirstBrandValueFilterSection(
        productFirstCacheKeys: Set<ProductOrBrandFirstCacheKey>,
    ): Map<ProductOrBrandFirstCacheKey, CachedBrandValueFilterSection> {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token

        return productFirstCacheKeys.associateWith { cacheKey ->
            val isNewProductCategoryPage = cacheKey.isNewProductCategoryPage

            val filterKeys = if (isNewProductCategoryPage) {
                listOf(catNavFilterFactory.sortBy(SORTING_NEWEST_KEY))
            } else {
                listOf()
            }
            val filterSections = catNavClient.getProductsCatNavFilterSections(
                categoryPathIdentifier = cacheKey.pathIdentifier,
                retailerToken = retailerToken,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 1L),
                filterKeys = filterKeys,
                returnOnlyNewProducts = isNewProductCategoryPage,
            ).filterSections

            CachedBrandValueFilterSection(getBrandValueFilterSection(filterSections))
        }
    }

    private fun getProductFirstTaxonomyTypeFilterSection(
        productFirstCacheKeys: Set<ProductFirstTaxonomyTypeCacheKey>,
    ): Map<ProductFirstTaxonomyTypeCacheKey, CachedTaxonomyTypeFilterSection> {
        return productFirstCacheKeys.associateWith { cacheKey ->
            val retailerToken = cacheKey.retailerToken
            val isNewProductCategoryPage = cacheKey.isNewProductCategoryPage

            val filterKeys = if (isNewProductCategoryPage) {
                listOf(catNavFilterFactory.sortBy(SORTING_NEWEST_KEY))
            } else {
                listOf()
            }
            val filterSections = catNavClient.getProductsCatNavFilterSections(
                categoryPathIdentifier = cacheKey.pathIdentifier,
                retailerToken = retailerToken,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 1L),
                filterKeys = filterKeys,
                returnOnlyNewProducts = isNewProductCategoryPage,
                filtersToReturn = listOf(FilterSection.FieldName.TAXONOMY_TYPE),
            ).filterSections

            CachedTaxonomyTypeFilterSection(getTaxonomyTypeFilterSection(filterSections))
        }
    }

    private fun getBrandFirstBrandValueFilterSection(
        brandFirstCacheKeys: Set<ProductOrBrandFirstCacheKey>,
    ): Map<ProductOrBrandFirstCacheKey, CachedBrandValueFilterSection> {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token

        return brandFirstCacheKeys.associateWith { cacheKey ->
            val isNewBrandCategoryPage = cacheKey.isNewProductCategoryPage
            val extractedCategoryPathIdentifier = cacheKey.pathIdentifier

            val filterSections = searchBrandsClient.fetchBrandFilterSections(
                categoryPathIdentifier = extractedCategoryPathIdentifier,
                retailerToken = retailerToken,
                filterKeys = if (isNewBrandCategoryPage) listOf(NEW_BRANDS_KEY) else listOf(),
            ).filterSections

            CachedBrandValueFilterSection(getBrandValueFilterSection(filterSections))
        }
    }

    private fun getProductSearchBrandValueFilterSection(
        productSearchCacheKeys: Set<ProductSearchCacheKey>,
    ): Map<ProductSearchCacheKey, CachedBrandValueFilterSection> {
        return productSearchCacheKeys.associateWith { cacheKey ->
            val requestId = ImpressionsRecorder.generateRequestId()
            val processQueryTextResponse = searchQueryProcessingClient.processQueryText(
                query = cacheKey.query,
                requestId = requestId,
                doQuerySpellCheck = null,
                referrerType = null,
                inputType = null,
            )
            val response = searchProductsClient.fetchProductFilterSections(
                searchSource = SearchSource.QUERY_PRODUCTS_WITH_LEAN_TILES,
                queryProductsRequest = QueryProductsRequest(
                    query = processQueryTextResponse.rawQueryText,
                    filterKeys = processQueryTextResponse.inferredFilterKeys,
                ),
                processQueryTextResponse = processQueryTextResponse,
            )
            val filterSections = response.refinementContainer?.filterSections.orEmpty()

            CachedBrandValueFilterSection(
                filterSections.firstOrNull { it.fieldName == FilterSection.FieldName.MAKER_VALUE },
            )
        }
    }

    private fun getBrandValueFilterSection(filterSections: List<FilterSection>): FilterSection? {
        return filterSections.firstOrNull { it.fieldName == FilterSection.FieldName.MAKER_VALUE }
    }

    private fun getTaxonomyTypeFilterSection(filterSections: List<FilterSection>): FilterSection? {
        return filterSections.firstOrNull { it.fieldName == FilterSection.FieldName.TAXONOMY_TYPE }
    }
}
