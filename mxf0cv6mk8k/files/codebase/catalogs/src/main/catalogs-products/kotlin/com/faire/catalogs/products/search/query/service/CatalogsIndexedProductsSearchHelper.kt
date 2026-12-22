package com.faire.catalogs.products.search.query.service

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.settings.CatalogsSearchSetting
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.BrandFacingProductSearchSettings
import com.faire.proto.data.Product
import com.faire.proto.search.RetrievalIntent
import com.faire.proto.search.RetrievalPurpose
import com.faire.proto.search.RetrievalStrategy
import com.faire.proto.search.RetrievalTarget
import com.faire.settings.Settings
import com.faire.vendor.elastic.elasticsearch.aggregations.ElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchAggregationsSearchResponse.Aggregations
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchResponse
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

private const val BACKFILL_MAX_ITERATIONS = 3

internal data class ProductsWithSignals(
    val products: List<Product>,
    val signalsByProductToken: Map<Token<PRODUCT>, IndexedProductSignalsHit>,
)

internal data class KeysetProductsPage(
    val products: List<Product>,
    val nextSearchAfter: List<FieldValue>?,
)

internal data class KeysetProductTokensPage(
    val productTokens: List<Token<PRODUCT>>,
    val nextSearchAfter: List<FieldValue>?,
)

@Singleton
internal class CatalogsIndexedProductsSearchHelper @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val elasticsearchSearcher: CatalogsElasticsearchSearcher,
    private val elasticsearchRequestBuilder: CatalogsElasticsearchRequestBuilder,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val settings: Settings,
) {
    /**
     * Executes an aggregation search to get counts for specific aggregations.
     * This avoids the 10,000 document limit that affects regular search totalHits.
     * Note: In the future we could explore using the count API instead of the aggregation request.
     */
    internal fun getAggregatedCounts(
        queryBuilder: ElasticsearchQueryBuilder,
        aggregations: List<ElasticsearchAggregation>,
    ): Aggregations {
        val aggregationRequest = elasticsearchRequestBuilder.getAggregationsSearchRequest(
            queryBuilder = queryBuilder,
            aggregations = aggregations,
        )

        val aggregationResponse = elasticsearchSearcher.search(
            searchRequest = aggregationRequest,
            retrievalIntent = RetrievalIntent(
                purpose = RetrievalPurpose.BRAND_FACING_PRODUCT_SEARCH,
                strategy = RetrievalStrategy.PRIMARY,
                target = RetrievalTarget.FILTERS,
            ),
        )

        return aggregationResponse.aggregations
    }

    /**
     * Returns true if the requested page falls outside the Elasticsearch max results window,
     * meaning no hits can be returned for this offset/pageSize combination.
     */
    internal fun isOffsetOutOfBounds(initialOffset: Int, pageSize: Int): Boolean {
        val maxHitsSize = settings.get(
            BrandFacingProductSearchSettings.BRAND_FACING_PRODUCT_SEARCH_ELASTICSEARCH_MAX_RESULTS_WINDOW,
        )
        return initialOffset >= maxHitsSize || initialOffset + pageSize > maxHitsSize
    }

    @Trace
    internal fun fetchProductsWithBackfill(
        queryBuilder: ElasticsearchQueryBuilder,
        sortOptions: List<ElasticsearchSortOption>,
        requestedPageSize: Int,
        initialOffset: Int,
        totalCount: Long,
        overrideLocaleKey: LocaleKey? = null,
    ): List<Product> = fetchWithBackfill(
        documentClass = Unit::class,
        queryBuilder = queryBuilder,
        sortOptions = sortOptions,
        requestedPageSize = requestedPageSize,
        initialOffset = initialOffset,
        totalCount = totalCount,
        overrideLocaleKey = overrideLocaleKey,
    )

    /**
     * Variant of [fetchProductsWithBackfill] that also surfaces the three signal fields
     * already indexed on `IndexedProduct` — `inventoryStatus`, `isSellingFast`,
     * `totalAvailableQuantity` — via a typed [IndexedProductSignalsHit] parse off the
     * same ES hits. Returned in lock-step with the products list (signal entries for
     * tokens dropped by the DB-backfill step are also dropped).
     *
     * Used by the brand-portal Products page to populate
     * `GetBrandProductsResponse.signalsByProductToken`. Other callers (eligible-products
     * search, recently-added drafts, unselectable products) continue to use
     * [fetchProductsWithBackfill], which makes no ES field projection.
     */
    @Trace
    internal fun fetchProductsWithSignalsAndBackfill(
        queryBuilder: ElasticsearchQueryBuilder,
        sortOptions: List<ElasticsearchSortOption>,
        requestedPageSize: Int,
        initialOffset: Int,
        totalCount: Long,
        overrideLocaleKey: LocaleKey? = null,
    ): ProductsWithSignals {
        val allSignals = mutableMapOf<Token<PRODUCT>, IndexedProductSignalsHit>()
        val products = fetchWithBackfill(
            documentClass = IndexedProductSignalsHit::class,
            queryBuilder = queryBuilder,
            sortOptions = sortOptions,
            requestedPageSize = requestedPageSize,
            initialOffset = initialOffset,
            totalCount = totalCount,
            overrideLocaleKey = overrideLocaleKey,
        ) { hit -> allSignals[hit.id.toToken()] = hit.document }
        val productTokens = products.mapNotNullToSet { it.token?.toToken<PRODUCT>() }
        return ProductsWithSignals(
            products = products,
            signalsByProductToken = allSignals.filterKeys { it in productTokens },
        )
    }

    @Trace
    internal fun fetchProductsAfter(
        brandToken: Token<BRAND>,
        queryBuilder: ElasticsearchQueryBuilder,
        sortOptions: List<ElasticsearchSortOption>,
        pageSize: Int,
        searchAfter: List<FieldValue>,
        overrideLocaleKey: LocaleKey? = null,
    ): KeysetProductsPage {
        val page = fetchProductTokensAfter(
            queryBuilder = queryBuilder,
            sortOptions = sortOptions,
            pageSize = pageSize,
            searchAfter = searchAfter,
        )
        val products = hydrateProductsFromElasticsearchHits(
            productTokens = page.productTokens,
            overrideLocaleKey = overrideLocaleKey,
            brandToken = brandToken,
        )
        return KeysetProductsPage(
            products = products,
            nextSearchAfter = page.nextSearchAfter,
        )
    }

    /** Like [fetchProductsAfter], without loading the products: only the tokens of the page's hits. */
    @Trace
    internal fun fetchProductTokensAfter(
        queryBuilder: ElasticsearchQueryBuilder,
        sortOptions: List<ElasticsearchSortOption>,
        pageSize: Int,
        searchAfter: List<FieldValue>,
    ): KeysetProductTokensPage {
        val searchResponse = elasticsearchSearcher.search(
            searchRequest = elasticsearchRequestBuilder.getHitRequest(
                queryBuilder = queryBuilder,
                documentClass = Unit::class,
                size = pageSize,
                sortOptions = sortOptions,
                searchAfter = searchAfter,
            ),
            retrievalIntent = RetrievalIntent(
                purpose = RetrievalPurpose.BRAND_FACING_PRODUCT_SEARCH,
                strategy = RetrievalStrategy.PRIMARY,
                target = RetrievalTarget.FILTERS,
            ),
            timeoutInterval = settings.get(CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT).value,
        )
        val hits = searchResponse.hits
        val nextSearchAfter = hits.lastOrNull()?.sortValues?.takeIf { hits.size >= pageSize }
        // An empty search_after would restart the scan from the first page instead of advancing.
        check(nextSearchAfter == null || nextSearchAfter.isNotEmpty()) { "Keyset hit is missing sort values" }
        return KeysetProductTokensPage(
            productTokens = hits.map { it.id.toToken<PRODUCT>() },
            nextSearchAfter = nextSearchAfter,
        )
    }

    /**
     * Shared backfill engine for the brand-portal product search. Walks ES hits page-by-page
     * (up to [BACKFILL_MAX_ITERATIONS]) and resolves them against the DB until we have
     * [requestedPageSize] non-deleted products, then truncates to that size.
     *
     * [documentClass] selects the ES field projection — `Unit::class` for callers that only need
     * the hit `id`, or a typed class for callers that need per-hit fields via [onHit].
     */
    private fun <T : Any> fetchWithBackfill(
        documentClass: KClass<T>,
        queryBuilder: ElasticsearchQueryBuilder,
        sortOptions: List<ElasticsearchSortOption>,
        requestedPageSize: Int,
        initialOffset: Int,
        totalCount: Long,
        overrideLocaleKey: LocaleKey?,
        onHit: (ElasticsearchHitsSearchResponse.Hit<T>) -> Unit = {},
    ): List<Product> {
        val allProducts = mutableListOf<Product>()
        var currentOffset = initialOffset
        var iteration = 0

        while (allProducts.size < requestedPageSize &&
            currentOffset < totalCount &&
            iteration < BACKFILL_MAX_ITERATIONS
        ) {
            val remainingNeeded = requestedPageSize - allProducts.size

            val elasticsearchRequest = elasticsearchRequestBuilder.getHitRequest(
                queryBuilder = queryBuilder,
                documentClass = documentClass,
                size = remainingNeeded,
                from = currentOffset,
                sortOptions = sortOptions,
            )

            val searchResponse = elasticsearchSearcher.search(
                searchRequest = elasticsearchRequest,
                retrievalIntent = RetrievalIntent(
                    purpose = RetrievalPurpose.BRAND_FACING_PRODUCT_SEARCH,
                    strategy = RetrievalStrategy.PRIMARY,
                    target = RetrievalTarget.FILTERS,
                ),
                timeoutInterval = settings.get(CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT).value,
            )

            if (searchResponse.hits.isEmpty()) {
                break
            }

            searchResponse.hits.forEach(onHit)
            val productTokens = searchResponse.hits.map { it.id.toToken<PRODUCT>() }

            val batchProducts = hydrateProductsFromElasticsearchHits(
                productTokens = productTokens,
                overrideLocaleKey = overrideLocaleKey,
            )

            allProducts.addAll(batchProducts)
            // Update offset based on the number of ES hits processed, not the number of valid products returned.
            // This ensures we properly advance through the ES result set even when some products are filtered out.
            currentOffset += searchResponse.hits.size
            iteration++
        }

        return allProducts.take(requestedPageSize)
    }

    private fun hydrateProductsFromElasticsearchHits(
        productTokens: List<Token<PRODUCT>>,
        overrideLocaleKey: LocaleKey?,
        brandToken: Token<BRAND>? = null,
    ): List<Product> {
        if (productTokens.isEmpty()) {
            return listOf()
        }
        return transactor.callPrimaryReadOnly { session ->
            val dbProducts = ProductQueries.findAllNonDeletedByTokens(
                session = session,
                tokens = productTokens,
            )
            val productsByToken = if (brandToken != null) {
                dbProducts.filter { it.brandToken == brandToken }.associateBy { it.token }
            } else {
                dbProducts.associateBy { it.token }
            }
            getWireAdapterGenerator(overrideLocaleKey)()
                .toWire(productTokens.mapNotNull { productsByToken[it] })
        }
    }

    private fun getWireAdapterGenerator(overrideLocaleKey: LocaleKey?): () -> WireAdapter {
        return if (overrideLocaleKey != null) {
            { dynamoLocalizableWireAdapterFactory.create(overrideLocaleKey) }
        } else {
            { wireAdapter }
        }
    }
}
