package com.faire.catalogs.web_bridge.service.search

import com.faire.catalogs.web_bridge.service.search.index.WebBridgeProductIndex
import com.faire.catalogs.web_bridge.service.search.query.WebBridgeProductFilters
import com.faire.catalogs.web_bridge.service.search.query.WebBridgeProductQueryBuilder
import com.faire.catalogs.web_bridge.service.search.schemas.IndexedWebBridgeProduct
import com.faire.catalogs.web_bridge.settings.WebBridgeSetting.CATALOGS_WEB_BRIDGE_ES_QUERY_TIMEOUT_MS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.search.RetrievalIntent
import com.faire.proto.search.RetrievalPurpose
import com.faire.proto.search.RetrievalStrategy
import com.faire.proto.search.RetrievalTarget
import com.faire.search.elasticsearch.ElasticsearchRequestHelper
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex
import com.faire.settings.Settings
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchClient
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchTraceAnnotator
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val QUERY_NAME = "false_oos_instock_lookup"
private const val MAX_RESULT_WINDOW = 10_000

/**
 * Narrow Elasticsearch lookup that answers: given a brand and a list of Faire
 * `Token<PRODUCT_OPTION>` ids, which of them are currently marked as in-stock by the most recent
 * WebBridge (Catalog Connect) crawl?
 *
 * Issues a single ES query against the `IndexedWebBridgeProduct` index, filtering on `brandToken`,
 * `faireProductOptionTokens` (the entity-resolution match stored on each crawled document), and
 * `inStock = true` server-side. Querying by the Faire option token directly removes the
 * `product_universe_product_option_prices` → `pageOptionToken` hop the false-OOS detection path
 * previously relied on. A single Faire option can map to multiple crawled documents (duplicate
 * listings), so results are de-duplicated into a set: any in-stock document is sufficient.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
class WebBridgeInStockLookup @Inject internal constructor(
    private val queryBuilder: WebBridgeProductQueryBuilder,
    private val index: WebBridgeProductIndex,
    private val settings: Settings,
    private val elasticsearchClient: ElasticsearchClient,
    private val elasticsearchRequestHelper: ElasticsearchRequestHelper,
    private val elasticsearchTraceAnnotator: ElasticsearchTraceAnnotator,
) {
    /**
     * Returns the subset of [faireProductOptionTokens] that the ES index reports as `inStock = true`
     * for the given [brandToken]. Returns an empty set when [faireProductOptionTokens] is empty (no
     * ES call).
     */
    @Trace
    fun findInStockFaireProductOptionTokens(
        brandToken: Token<BRAND>,
        faireProductOptionTokens: List<String>,
    ): Set<String> {
        if (faireProductOptionTokens.isEmpty()) return setOf()

        val filters = WebBridgeProductFilters(
            includeSkipped = true,
            includeNonVisible = true,
            faireProductOptionTokens = faireProductOptionTokens,
            inStock = true,
        )
        val esQuery = queryBuilder.build(brandToken, filters)

        val searchRequest = ElasticsearchHitsSearchRequest(
            index = index.getAlias(AliasedElasticsearchIndex.Alias.READ),
            queryBuilder = esQuery,
            // One Faire option can match multiple crawled documents (duplicate listings), so the hit
            // count can exceed the input size; cap at MAX_RESULT_WINDOW and de-dupe below.
            size = MAX_RESULT_WINDOW,
            from = 0,
            sortOptions = listOf(),
            documentClass = IndexedWebBridgeProduct::class,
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

        val response = elasticsearchRequestHelper.withMetricsClient(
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

        return response.hits.mapNotNullTo(mutableSetOf()) { it.document.faireProductOptionToken }
    }
}
