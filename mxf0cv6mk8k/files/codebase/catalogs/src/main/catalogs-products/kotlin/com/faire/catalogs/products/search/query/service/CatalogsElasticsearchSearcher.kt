package com.faire.catalogs.products.search.query.service

import co.elastic.clients.elasticsearch.core.SearchRequest
import co.elastic.clients.transport.rest_client.RestClientOptions
import com.faire.catalogs.settings.CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.proto.search.RetrievalIntent
import com.faire.search.elasticsearch.ElasticsearchRequestHelper
import com.faire.settings.Settings
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchAggregationsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchAggregationsSearchResponse
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchClient
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchResponse
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchTraceAnnotator
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.elasticsearch.client.RequestOptions

private val logger = Logger.getLogger(ProductArea.BRAND_PORTAL_SEARCH)

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchSearcher @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
    private val elasticsearchClient: ElasticsearchClient,
    private val sessionDataProvider: SessionDataProvider,
    private val elasticsearchRequestHelper: ElasticsearchRequestHelper,
    private val elasticsearchTraceAnnotator: ElasticsearchTraceAnnotator,
) {
    @Trace
    fun <T : Any> search(
        searchRequest: ElasticsearchHitsSearchRequest<T>,
        retrievalIntent: RetrievalIntent,
        timeoutInterval: Long = settings.get(CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT).value,
        queryName: String? = null,
    ): ElasticsearchHitsSearchResponse<T> {
        check(!transactor.inTransaction()) { "Can't call Elasticsearch from a transaction" }
        if (searchRequest.index.isEmpty()) {
            logger.warn(RuntimeException(), "Elasticsearch searcher called without an index")
        }

        recordRequestQuery(
            request = searchRequest.toSearchRequest(),
            queryName = queryName,
            queryKey = ElasticsearchTraceAnnotator.QueryKey.QUERY,
        )

        return elasticsearchRequestHelper.withMetricsClient(
            requestType = ElasticsearchRequestHelper.RequestType.Search(
                ElasticsearchRequestHelper.SearchRequestType.HITS_ONLY,
            ),
            index = searchRequest.index,
            clusterName = elasticsearchClient.cluster,
            retrievalTarget = retrievalIntent.target,
            retrievalPurpose = retrievalIntent.purpose,
            retrievalStrategy = retrievalIntent.strategy,
            queryName = queryName,
        ) {
            elasticsearchRequestHelper.runWithTimeout(timeoutInterval) {
                elasticsearchClient.searchHits(
                    request = searchRequest,
                    retrievalIntent = retrievalIntent,
                    queryName = queryName,
                )
            }
        }
    }

    @Trace
    fun search(
        searchRequest: ElasticsearchAggregationsSearchRequest,
        retrievalIntent: RetrievalIntent,
        timeoutInterval: Long = settings.get(CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT).value,
        queryName: String? = null,
    ): ElasticsearchAggregationsSearchResponse {
        check(!transactor.inTransaction()) { "Can't call Elasticsearch from a transaction" }

        recordRequestQuery(
            request = searchRequest.toSearchRequest(),
            queryName = queryName,
            queryKey = ElasticsearchTraceAnnotator.QueryKey.AGGREGATION_QUERY,
        )

        val options = RestClientOptions.Builder(RequestOptions.DEFAULT.toBuilder()).build()
        val optionsWithSettingQueryParams = options.with { builder ->
            val sessionData = sessionDataProvider.get()
            val preference = sessionData?.userToken?.id ?: sessionData?.userSessionToken?.id
            if (preference != null) {
                builder.setParameter("preference", sessionData!!.userSessionToken.tokenId)
            }
        }

        return elasticsearchRequestHelper.withMetricsClient(
            requestType = ElasticsearchRequestHelper.RequestType.Search(
                ElasticsearchRequestHelper.SearchRequestType.AGGREGATIONS_ONLY,
            ),
            index = searchRequest.index,
            clusterName = elasticsearchClient.cluster,
            retrievalTarget = retrievalIntent.target,
            retrievalPurpose = retrievalIntent.purpose,
            retrievalStrategy = retrievalIntent.strategy,
            queryName = queryName,
        ) {
            elasticsearchRequestHelper.runWithTimeout(timeoutInterval) {
                elasticsearchClient.searchAggregations(
                    request = searchRequest,
                    transportOptions = optionsWithSettingQueryParams,
                    retrievalIntent = retrievalIntent,
                    queryName = queryName,
                )
            }
        }
    }

    private fun recordRequestQuery(
        request: SearchRequest,
        queryName: String?,
        queryKey: ElasticsearchTraceAnnotator.QueryKey,
    ) {
        elasticsearchTraceAnnotator.annotateTrace(
            queryKey = queryKey,
            queryName = queryName,
            request = request,
        )
    }
}
