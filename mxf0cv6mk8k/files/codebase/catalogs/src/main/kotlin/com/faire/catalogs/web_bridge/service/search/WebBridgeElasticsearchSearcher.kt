package com.faire.catalogs.web_bridge.service.search

import com.faire.catalogs.proto.SearchWebBridgeProductsRpcRequest
import com.faire.catalogs.proto.SearchWebBridgeProductsRpcResponse
import com.faire.catalogs.web_bridge.service.search.index.WebBridgeProductIndex
import com.faire.catalogs.web_bridge.service.search.query.WebBridgeProductFilters
import com.faire.catalogs.web_bridge.service.search.query.WebBridgeProductQueryBuilder
import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProduct
import com.faire.catalogs.web_bridge.settings.WebBridgeSetting.CATALOGS_WEB_BRIDGE_ES_QUERY_TIMEOUT_MS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.search.RetrievalIntent
import com.faire.proto.search.RetrievalPurpose
import com.faire.proto.search.RetrievalStrategy
import com.faire.proto.search.RetrievalTarget
import com.faire.search.elasticsearch.ElasticsearchRequestHelper
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import com.faire.settings.Settings
import com.faire.vendor.elastic.elasticsearch.aggregations.CardinalityElasticsearchAggregation
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchClient
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchResponse
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchTraceAnnotator
import com.faire.vendor.elastic.elasticsearch.client.FieldCollapseConfig
import com.faire.vendor.elastic.elasticsearch.client.TextMatchElasticsearchAggregationsSearchRequest
import com.faire.vendor.elastic.elasticsearch.queries.ElasticsearchQueryBuilder
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOption
import com.faire.vendor.elastic.elasticsearch.sorting.ElasticsearchSortOrder
import com.faire.vendor.elastic.elasticsearch.sorting.FieldElasticsearchSortOption
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val QUERY_NAME = "web_bridge_product_search"
private const val DISTINCT_PRODUCTS_AGGREGATION = "distinct_products"
private const val MAX_PAGE_SIZE = 100
// ES default max result window is 10,000. This is the upper bound for the options fetch query.
private const val MAX_OPTIONS_FETCH_SIZE = 10_000

/**
 * Searches web bridge products in Elasticsearch with product-level pagination.
 *
 * The ES index stores one document per product option. To paginate at the product level,
 * we use three queries:
 * 1. A collapsed query on [IndexedWebBridgeProduct.PAGE_TOKEN] to get one hit per product
 *    with native from/size pagination.
 * 2. A cardinality aggregation to count the true number of distinct products (ES field
 *    collapse does not adjust totalHits — it still reflects the document count).
 * 3. A follow-up query to fetch all options for the products on the current page.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
internal class WebBridgeElasticsearchSearcher @Inject constructor(
    private val queryBuilder: WebBridgeProductQueryBuilder,
    private val index: WebBridgeProductIndex,
    private val settings: Settings,
    private val transactor: Transactor,
    private val elasticsearchClient: ElasticsearchClient,
    private val elasticsearchRequestHelper: ElasticsearchRequestHelper,
    private val elasticsearchTraceAnnotator: ElasticsearchTraceAnnotator,
) {
    @Trace
    fun search(
        brandToken: Token<BRAND>,
        request: SearchWebBridgeProductsRpcRequest,
    ): SearchWebBridgeProductsRpcResponse {
        check(!transactor.inTransaction()) { "Can't call Elasticsearch from a transaction" }

        val includeSkipped = request.includeSkipped ?: false
        val includeNonVisible = request.includeNonVisible ?: false
        val filters = WebBridgeProductFilters(
            query = request.query?.takeIf { it.isNotBlank() },
            includeSkipped = includeSkipped,
            includeNonVisible = includeNonVisible,
            onFaire = request.onFaire,
            relevancePriorities = request.relevancePriorities.takeIf { it.isNotEmpty() },
            relevanceClusters = request.relevanceClusters.takeIf { it.isNotEmpty() },
            runToken = request.runToken?.takeIf { it.isNotBlank() },
        )
        val sortBy = WebBridgeProductSortByResolver.resolve(request.sortBy)
        val esQuery = queryBuilder.build(brandToken, filters)
        val sortOptions = queryBuilder.buildSortOptions(sortBy)

        val pageSize = (request.pageSize ?: 20).coerceIn(1, MAX_PAGE_SIZE)
        val from = (request.from ?: 0).coerceIn(0, MAX_OPTIONS_FETCH_SIZE - pageSize)

        // Add pageToken as tie-breaker for deterministic pagination across pages.
        val sortWithTieBreaker = sortOptions + FieldElasticsearchSortOption(
            field = IndexedWebBridgeProduct.PAGE_TOKEN,
            sortOrder = ElasticsearchSortOrder.ASC,
        )

        // Query 1: Collapsed query to get one hit per product with native pagination.
        val collapsedResponse = executeSearch(
            esQuery = esQuery,
            sortOptions = sortWithTieBreaker,
            size = pageSize,
            from = from,
            collapseConfig = FieldCollapseConfig(field = IndexedWebBridgeProduct.PAGE_TOKEN),
        )

        val pageTokens = collapsedResponse.hits.map { it.document.pageToken }

        if (collapsedResponse.totalHits == 0L) {
            return SearchWebBridgeProductsRpcResponse(
                products = listOf(),
                totalHits = 0,
            )
        }

        // ES field collapse does not adjust totalHits — it still reflects the total number
        // of matching documents (options), not the number of collapsed groups (products).
        // Use a cardinality aggregation to get the true product count.
        val totalProducts = getDistinctProductCount(esQuery)

        if (pageTokens.isEmpty()) {
            return SearchWebBridgeProductsRpcResponse(
                products = listOf(),
                totalHits = totalProducts,
            )
        }

        // Query 2: Fetch all options for the products on this page.
        val optionsFilters = WebBridgeProductFilters(
            includeSkipped = includeSkipped,
            includeNonVisible = includeNonVisible,
            pageTokens = pageTokens,
        )
        val optionsQuery = queryBuilder.build(brandToken, optionsFilters)
        val optionsResponse = executeSearch(
            esQuery = optionsQuery,
            sortOptions = listOf(
                FieldElasticsearchSortOption(
                    field = IndexedWebBridgeProduct.PRODUCT_OPTION_ORDER,
                    sortOrder = ElasticsearchSortOrder.ASC,
                ),
            ),
            size = MAX_OPTIONS_FETCH_SIZE,
            from = 0,
        )

        // Group options by pageToken, preserving the collapsed query's sort order.
        val optionsByPageToken = optionsResponse.hits
            .map { it.document }
            .groupBy { it.pageToken }

        val products = pageTokens.mapNotNull { pageToken ->
            val options = optionsByPageToken[pageToken] ?: return@mapNotNull null
            toProduct(options)
        }

        return SearchWebBridgeProductsRpcResponse(
            products = products,
            totalHits = totalProducts,
        )
    }

    private fun getDistinctProductCount(
        esQuery: ElasticsearchQueryBuilder,
    ): Long {
        val aggregationRequest = TextMatchElasticsearchAggregationsSearchRequest(
            index = index.getAlias(AliasedElasticsearchIndex.Alias.READ),
            queryBuilder = esQuery,
            aggregations = listOf(
                CardinalityElasticsearchAggregation(
                    name = DISTINCT_PRODUCTS_AGGREGATION,
                    field = IndexedWebBridgeProduct.PAGE_TOKEN,
                ),
            ),
        )

        val retrievalIntent = RetrievalIntent(
            purpose = RetrievalPurpose.WEB_BRIDGE_PRODUCT_SEARCH,
            strategy = RetrievalStrategy.PRIMARY,
            target = RetrievalTarget.RESULTS,
        )

        val timeoutMs = settings.get(CATALOGS_WEB_BRIDGE_ES_QUERY_TIMEOUT_MS)

        val aggregationResponse = elasticsearchRequestHelper.withMetricsClient(
            requestType = ElasticsearchRequestHelper.RequestType.Search(
                ElasticsearchRequestHelper.SearchRequestType.AGGREGATIONS_ONLY,
            ),
            index = aggregationRequest.index,
            clusterName = elasticsearchClient.cluster,
            retrievalTarget = retrievalIntent.target,
            retrievalPurpose = retrievalIntent.purpose,
            retrievalStrategy = retrievalIntent.strategy,
            queryName = QUERY_NAME,
        ) {
            elasticsearchRequestHelper.runWithTimeout(timeoutMs) {
                elasticsearchClient.searchAggregations(
                    request = aggregationRequest,
                    retrievalIntent = retrievalIntent,
                    queryName = QUERY_NAME,
                )
            }
        }

        return aggregationResponse.aggregations.getCount(DISTINCT_PRODUCTS_AGGREGATION) ?: 0L
    }

    private fun executeSearch(
        esQuery: ElasticsearchQueryBuilder,
        sortOptions: List<ElasticsearchSortOption>,
        size: Int,
        from: Int,
        collapseConfig: FieldCollapseConfig? = null,
    ): ElasticsearchHitsSearchResponse<IndexedWebBridgeProduct> {
        val searchRequest = ElasticsearchHitsSearchRequest(
            index = index.getAlias(AliasedElasticsearchIndex.Alias.READ),
            queryBuilder = esQuery,
            size = size,
            from = from,
            sortOptions = sortOptions,
            documentClass = IndexedWebBridgeProduct::class,
            collapseConfig = collapseConfig,
        )

        val retrievalIntent = RetrievalIntent(
            purpose = RetrievalPurpose.WEB_BRIDGE_PRODUCT_SEARCH,
            strategy = RetrievalStrategy.PRIMARY,
            target = RetrievalTarget.RESULTS,
        )

        elasticsearchTraceAnnotator.annotateTrace(
            queryKey = ElasticsearchTraceAnnotator.QueryKey.QUERY,
            queryName = QUERY_NAME,
            request = searchRequest.toSearchRequest(),
        )

        val timeoutMs = settings.get(CATALOGS_WEB_BRIDGE_ES_QUERY_TIMEOUT_MS)

        return elasticsearchRequestHelper.withMetricsClient(
            requestType = ElasticsearchRequestHelper.RequestType.Search(
                ElasticsearchRequestHelper.SearchRequestType.HITS_ONLY,
            ),
            index = searchRequest.index,
            clusterName = elasticsearchClient.cluster,
            retrievalTarget = retrievalIntent.target,
            retrievalPurpose = retrievalIntent.purpose,
            retrievalStrategy = retrievalIntent.strategy,
            queryName = QUERY_NAME,
        ) {
            elasticsearchRequestHelper.runWithTimeout(timeoutMs) {
                elasticsearchClient.searchHits(
                    request = searchRequest,
                    retrievalIntent = retrievalIntent,
                    queryName = QUERY_NAME,
                )
            }
        }
    }

    private fun toProduct(
        options: List<IndexedWebBridgeProduct>,
    ): SearchWebBridgeProductsRpcResponse.WebBridgeProduct {
        val first = options.first()
        return SearchWebBridgeProductsRpcResponse.WebBridgeProduct(
            pageToken = first.pageToken,
            title = first.title,
            description = first.description,
            categories = first.categories,
            url = first.url,
            heroImageUrl = first.heroImageUrl,
            options = options.map { it.toOptionProto() },
            relevancePriority = first.relevancePriority,
            relevanceCluster = first.relevanceCluster,
        )
    }

    private fun IndexedWebBridgeProduct.toOptionProto(): SearchWebBridgeProductsRpcResponse.WebBridgeProductOption {
        return SearchWebBridgeProductsRpcResponse.WebBridgeProductOption(
            pageOptionToken = token,
            sku = sku,
            imageUrls = imageUrls,
            inStock = inStock,
            confidenceScore = confidenceScore,
            faireProductToken = faireProductToken,
            faireProductOptionToken = faireProductOptionToken,
            bestSellerOrNewProduct = bestSellerOrNewProduct,
            price = toFaireMoney(),
            productOptionOrder = productOptionOrder,
            isSkipped = isSkipped,
        )
    }

    private fun IndexedWebBridgeProduct.toFaireMoney(): FaireMoney? {
        val cents = priceAmountCents ?: return null
        return FaireMoney(
            amountCents = cents,
            currency = priceCurrency,
        )
    }
}
