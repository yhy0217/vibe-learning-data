package com.faire.catalogs.products.service

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.catalogs.products.persistence.queries.RecentlyAddedDraftProductQueryResult
import com.faire.catalogs.products.search.query.service.IndexedProductSignalsHit
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.localization.LocaleKey
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.Transactor
import com.faire.prepack.PrePackUtils
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.SearchEligibleProductsRequest
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.PRODUCT_TYPE
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.BrandProductsFilterRequest.ProductType
import com.faire.proto.product.BrandProductsFilterRequest.StateCategory
import com.faire.proto.product.GetBrandProductsRequest.SortBy
import com.faire.proto.product.GetBrandProductsResponse.FilterOptions
import com.faire.proto.product.GetBrandProductsResponse.FilterOptions.FilterOptionValue
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

/**
 * Provides querying product support for Brand's within their portal.
 */
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@Singleton
internal class BrandProductsSearchService @Inject constructor(
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val dataLoader: DataLoader,
    private val searchDataLoader: SearchDataLoader,
    private val keysetSearchDataLoader: KeysetSearchDataLoader,
    private val prePackUtils: PrePackUtils,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val brandCatalogSizeCache = redisOnlyCacheProvider.getRedisLoadingCache<Token<BRAND>, Long>(
        cacheName = "BrandProductsSearchService.brandCatalogSizeCache",
        expireAfter = Duration.ofHours(1L),
        valueTypeLiteral = typeLiteral<Long>(),
        loader = { brandTokens ->
            brandTokens.associateWith { getBrandCatalogSizeFromDb(it) }
        },
        cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.BRAND_PORTAL_SEARCH,
    )

    fun getBrandCatalogSize(brandToken: Token<BRAND>): Long {
        return brandCatalogSizeCache.get(brandToken)
    }

    fun getProducts(request: GetProductsRequest): GetProductsResult {
        val totalResultsByInventoryState = searchDataLoader.getCountsByRequestedState(request)
        val productResults = searchDataLoader.queryProducts(request)
        val enhancedProducts = enhanceProductWithSource(productResults.products)
        val productViewColumnFilterOptions = getProductViewColumnFilterOptions(request)

        val shouldDisplayBestsellersFilter = productResults.bestsellerCount > 0 ||
            request.productFilters.isBrandBestseller == true

        return GetProductsResult(
            products = enhancedProducts,
            totalResults = productResults.totalCount,
            totalResultsByInventoryState = totalResultsByInventoryState,
            productViewColumnFilterOptions = productViewColumnFilterOptions,
            shouldDisplayBestsellersFilter = shouldDisplayBestsellersFilter,
            signalsByProductToken = productResults.signalsByProductToken,
        )
    }

    fun getProductsAfter(request: GetProductsAfterRequest): ProductsAfterResult {
        val result = keysetSearchDataLoader.queryProductsAfter(request)
        return result.copy(products = enhanceProductWithSource(result.products))
    }

    fun getProductTokensAfter(request: GetProductsAfterRequest): ProductTokensAfterResult =
        keysetSearchDataLoader.queryProductTokensAfter(request)

    fun getRecentlyAddedDraftProducts(
        brandToken: Token<BRAND>,
        pageNumber: Long,
        pageSize: Long,
        recentDays: Int,
    ): GetProductsResult {
        val productResults = dataLoader.getRecentlyAddedDraftProduct(
            brandToken = brandToken,
            pageNumber = pageNumber.toInt(),
            pageSize = pageSize.toInt(),
            recentDays = recentDays,
        )

        return GetProductsResult(
            products = productResults.results,
            totalResults = productResults.totalCount,
            totalResultsByInventoryState = mapOf(),
        )
    }

    fun getRecentlyAddedDraftProductCountAndLatestCreatedAt(
        brandToken: Token<BRAND>,
        recentDays: Int,
    ): RecentlyAddedDraftProductQueryResult? {
        return dataLoader.getRecentlyAddedDraftProductCountAndLatestCreatedAt(brandToken, recentDays)
    }

    fun searchEligibleProducts(
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
        query: String?,
        prefixMatchSkuOnly: Boolean,
        enableOptionLevelFiltering: Boolean,
        selectabilityFilter: ProductSelectabilityFilter,
        returnUnselectableProducts: Boolean,
        searchFilter: ProductSearchFilter,
        sortBy: SearchEligibleProductsRequest.SortBy?,
        mergePrePacksIntoOptions: Boolean,
    ): QueryResultWithTotalCount<Product> {
        val productResults = searchDataLoader.getPaginatedProducts(
            brandToken = brandToken,
            pageNumber = pageNumber,
            pageSize = pageSize,
            query = query,
            enableOptionLevelFiltering = enableOptionLevelFiltering,
            prefixMatchSkuOnly = prefixMatchSkuOnly,
            searchFilter = searchFilter,
            selectabilityFilter = selectabilityFilter,
            returnUnselectableProducts = returnUnselectableProducts,
            sortBy = sortBy,
        )

        val products = if (mergePrePacksIntoOptions) {
            enhanceProductsWithPrePacks(productResults.results)
        } else {
            productResults.results
        }

        return QueryResultWithTotalCount(
            totalCount = productResults.totalCount,
            results = products,
        )
    }

    fun findProductByGtin(brandToken: Token<BRAND>, gtin: String): Product? {
        // First try exact match
        var product = dataLoader.findByGtin(brandToken, gtin)

        // If not found and the GTIN has leading zeros, try with leading zeros removed
        if (product == null && gtin.startsWith("0")) {
            val trimmedGtin = gtin.trimStart('0')
            if (trimmedGtin.isNotEmpty()) {
                product = dataLoader.findByGtin(brandToken, trimmedGtin)
            }
        }

        return product
    }

    /**
     * Look up a product owned by [brandToken] that has a non-deleted option whose SKU (brandCode) matches [sku].
     *
     * Used by the find-eligible API as a fallback for brands that print SKU-based barcodes instead of GTINs.
     */
    fun findProductBySku(brandToken: Token<BRAND>, sku: String): Product? {
        return dataLoader.findBySku(brandToken, sku)
    }

    fun findProductByToken(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        mergePrePacksIntoOptions: Boolean,
    ): Product? {
        val product = dataLoader.findByToken(
            productToken = productToken,
            brandToken = brandToken,
        ) ?: return null

        return if (mergePrePacksIntoOptions) {
            enhanceProductsWithPrePacks(listOf(product)).single()
        } else {
            product
        }
    }

    private fun enhanceProductsWithPrePacks(products: List<Product>): List<Product> {
        return transactor.callPrimaryReadOnly { session ->
            prePackUtils.enhanceProductsWithPrePacks(
                session = session,
                products = products,
            )
        }
    }

    @Trace
    private fun getBrandCatalogSizeFromDb(brandToken: Token<BRAND>): Long {
        return dataLoader.getBrandProductCount(brandToken)
    }

    private fun getWireAdapterGenerator(request: GetProductsRequest): () -> WireAdapter {
        return if (request.overrideLocaleKey != null) {
            { dynamoLocalizableWireAdapterFactory.create(request.overrideLocaleKey) }
        } else {
            { wireAdapter }
        }
    }

    private fun enhanceProductWithSource(
        products: List<Product>,
    ): List<Product> {
        val productTokens = products.map { it.token!!.toToken<PRODUCT>() }
        val productSources = dataLoader.findCreationSourceForProducts(productTokens)

        return products.map { proto: Product ->
            val creationSource = productSources[proto.token!!.toToken()]

            if (creationSource != null) {
                proto.copy(createdWith = creationSource.createdWith)
            } else {
                proto
            }
        }
    }

    private fun getProductViewColumnFilterOptions(request: GetProductsRequest): Map<String, FilterOptions> {
        return mapOf(
            PRODUCT_TYPE.name to getTaxonomyTypeFilterOptions(request),
        )
    }

    private fun getTaxonomyTypeFilterOptions(request: GetProductsRequest): FilterOptions {
        val taxonomyTypes = searchDataLoader.getProductTaxonomyTypes(request, getWireAdapterGenerator(request))

        val taxonomyTypeFilterOptionValues = taxonomyTypes.map { taxonomyType ->
            FilterOptionValue(name = taxonomyType.name, token = taxonomyType.token)
        }.sortedBy { it.name }

        return FilterOptions(taxonomyTypeFilterOptionValues)
    }

    /**
     * Request object for [getProducts].
     */
    data class GetProductsRequest(
        val brandToken: Token<BRAND>,
        val pageNumber: Long,
        val pageSize: Long,
        val sortBy: SortBy,
        val productFilters: InternalProductFilters,
        val overrideLocaleKey: LocaleKey?,
    )

    data class GetProductsAfterRequest(
        val brandToken: Token<BRAND>,
        val pageSize: Int,
        val sortBy: SortBy,
        val productFilters: InternalProductFilters,
        val overrideLocaleKey: LocaleKey?,
        /** Sort values of the last product on the previous page; empty for the first page. */
        val searchAfter: List<FieldValue>,
    )

    /** A keyset page; [nextSearchAfter] is null once the scan is exhausted. */
    data class ProductsAfterResult(
        val products: List<Product>,
        val nextSearchAfter: List<FieldValue>?,
    )

    /** A keyset page of product tokens; [nextSearchAfter] is null once the scan is exhausted. */
    data class ProductTokensAfterResult(
        val productTokens: List<Token<PRODUCT>>,
        val nextSearchAfter: List<FieldValue>?,
    )

    /** Filters for [searchEligibleProducts] that are affected by returnUnselectableProducts. */
    data class ProductSelectabilityFilter(
        val excludeNotForSaleProducts: Boolean,
        val preorderFilter: PreorderFilter,
        val shippingWindow: ShippingWindow?,
    ) {
        companion object {
            val DEFAULT = ProductSelectabilityFilter(
                excludeNotForSaleProducts = false,
                preorderFilter = PreorderFilter.ALL,
                shippingWindow = null,
            )
        }
    }

    /** Filters for [searchEligibleProducts] that are applied even if returnUnselectableProducts is true. */
    data class ProductSearchFilter(
        val excludeOpenSizingProducts: Boolean,
        val excludeCustomizableProducts: Boolean,
        val brandProductTagTokens: List<Token<BRAND_PRODUCT_TAG>>,
        val excludeProductBasedCollectionTokens: List<Token<PRODUCT_BASED_COLLECTION>>,
    ) {
        companion object {
            val DEFAULT = ProductSearchFilter(
                excludeOpenSizingProducts = false,
                excludeCustomizableProducts = false,
                brandProductTagTokens = listOf(),
                excludeProductBasedCollectionTokens = listOf(),
            )
        }
    }

    /**
     * Data-loader for implementing between catalogs and backend service.
     */
    interface DataLoader {
        fun getBrandProductCount(brandToken: Token<BRAND>): Long

        fun findCreationSourceForProducts(
            productTokens: Collection<Token<PRODUCT>>,
        ): Map<Token<PRODUCT>, ProductCreationSource>

        fun getRecentlyAddedDraftProduct(
            brandToken: Token<BRAND>,
            pageNumber: Int,
            pageSize: Int,
            recentDays: Int,
        ): QueryResultWithTotalCount<Product>

        fun getRecentlyAddedDraftProductCountAndLatestCreatedAt(
            brandToken: Token<BRAND>,
            recentDays: Int,
        ): RecentlyAddedDraftProductQueryResult?

        fun getPaginatedProducts(
            brandToken: Token<BRAND>,
            pageNumber: Int,
            pageSize: Int,
            query: String?,
            prefixMatchSkuOnly: Boolean,
            enableOptionLevelFiltering: Boolean,
            selectabilityFilter: ProductSelectabilityFilter,
            returnUnselectableProducts: Boolean,
            searchFilter: ProductSearchFilter,
            sortBy: SearchEligibleProductsRequest.SortBy?,
        ): QueryResultWithTotalCount<Product>

        fun findByGtin(
            brandToken: Token<BRAND>,
            gtin: String,
        ): Product?

        fun findBySku(
            brandToken: Token<BRAND>,
            sku: String,
        ): Product?

        fun findByToken(
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
        ): Product?
    }

    /**
     * Search Data-loader for implementing between catalogs and backend service.
     */
    interface SearchDataLoader {
        fun getCountsByRequestedState(
            request: GetProductsRequest,
        ): Map<StateCategory, Long>

        fun queryProducts(
            request: GetProductsRequest,
        ): ProductQueryResult

        fun getProductTaxonomyTypes(
            request: GetProductsRequest,
            wireAdapterGenerator: () -> WireAdapter,
        ): List<TaxonomyType>

        fun getPaginatedProducts(
            brandToken: Token<BRAND>,
            pageNumber: Int,
            pageSize: Int,
            query: String?,
            prefixMatchSkuOnly: Boolean,
            enableOptionLevelFiltering: Boolean,
            selectabilityFilter: ProductSelectabilityFilter,
            returnUnselectableProducts: Boolean,
            searchFilter: ProductSearchFilter,
            sortBy: SearchEligibleProductsRequest.SortBy?,
        ): QueryResultWithTotalCount<Product>
    }

    /**
     * Keyset (search_after) reads, which only the Elasticsearch index can serve.
     */
    interface KeysetSearchDataLoader {
        fun queryProductsAfter(request: GetProductsAfterRequest): ProductsAfterResult

        fun queryProductTokensAfter(request: GetProductsAfterRequest): ProductTokensAfterResult
    }

    /**
     * Result from querying products with additional aggregation data.
     */
    data class ProductQueryResult(
        val products: List<Product>,
        val totalCount: Long,
        val bestsellerCount: Long,
        /**
         * Per-product inventory-signal projection from ES, populated only by the
         * brand-portal Products page path. Empty when the data loader's call site
         * does not request signals (e.g., recently-added drafts).
         */
        val signalsByProductToken: Map<Token<PRODUCT>, IndexedProductSignalsHit> = mapOf(),
    )

    companion object {
        const val DEFAULT_RECENT_DAYS = 7
    }

    /**
     * Products a brand selected: every product matching any group, plus [includedProductTokens], minus
     * [excludedProductTokens].
     */
    data class InternalProductSelection(
        val groups: List<InternalProductFilters>,
        val includedProductTokens: Set<Token<PRODUCT>>,
        val excludedProductTokens: Set<Token<PRODUCT>>,
    ) {
        init {
            require(groups.isNotEmpty() || includedProductTokens.isNotEmpty()) {
                "selection must have at least one group or included product"
            }
        }
    }

    /**
     * Encapsulates different filters a brand can use to filter their products in the Brand portal.
     */
    data class InternalProductFilters(
        val state: StateCategory? = null,
        val query: String? = null,
        val productTypeFilters: Map<ProductType, Boolean> = mapOf(),
        val brandAvailability: Product.BrandAvailability? = null,
        val brandProductFilters: List<BrandProductFilter> = listOf(),
        val webBridgeImportJobTokens: List<Token<WEB_BRIDGE_IMPORT_JOB>> = listOf(),
        val isBrandBestseller: Boolean? = null,
        val productTokens: Set<Token<PRODUCT>> = setOf(),
        val selection: InternalProductSelection? = null,
    ) {
        val hasBrandProductFilters = brandProductFilters.isNotEmpty()

        companion object {
            fun fromBrandProductsFilterRequest(
                brandProductsFilterRequest: BrandProductsFilterRequest?,
            ): InternalProductFilters {
                if (brandProductsFilterRequest == null) {
                    return InternalProductFilters()
                }

                val mergedTokens = (
                    listOfNotNull(brandProductsFilterRequest.webBridgeImportJobToken?.toToken<WEB_BRIDGE_IMPORT_JOB>()) +
                        brandProductsFilterRequest.webBridgeImportJobTokens.map { it.toToken<WEB_BRIDGE_IMPORT_JOB>() }
                    ).distinct()

                return InternalProductFilters(
                    state = brandProductsFilterRequest.state,
                    query = brandProductsFilterRequest.query?.trimToNull(),
                    brandAvailability = brandProductsFilterRequest.brandAvailability,
                    productTypeFilters = brandProductsFilterRequest.productTypeFilters.associateWith { true },
                    brandProductFilters = brandProductsFilterRequest.brandProductFilters,
                    webBridgeImportJobTokens = mergedTokens,
                    isBrandBestseller = brandProductsFilterRequest.isBrandBestseller,
                )
            }
        }
    }

    /**
     * Defines the result for querying recently added products.
     */
    data class RecentlyAddedDraftProductQueryResult(
        val totalCount: Long,
        val latestCreatedAt: DateTime?,
    )
}

/**
 * Defines results with companion data when a brand queries products.
 */
internal data class GetProductsResult(
    val products: List<Product>,
    val totalResults: Long,
    val totalResultsByInventoryState: Map<StateCategory, Long>,
    val productViewColumnFilterOptions: Map<String, FilterOptions> = mapOf(),
    val shouldDisplayBestsellersFilter: Boolean = false,
    val signalsByProductToken: Map<Token<PRODUCT>, IndexedProductSignalsHit> = mapOf(),
)
