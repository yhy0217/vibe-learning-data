package com.faire.catalogs.products.search.indexer.writer.service

import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchElasticsearchLatencyEventMetric
import com.faire.catalogs.products.search.metrics.CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric
import com.faire.catalogs.products.search.metrics.ElasticsearchOperationType
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.search.elasticsearch.index.AliasedElasticsearchIndex.Alias
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Wrapper around [BrandProductSearchIndexElasticsearchWriter] that adds metrics recording.
 * This class handles the responsibility of recording latency metrics while delegating
 * the actual Elasticsearch operations to the underlying writer.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexElasticsearchWriterWithMetrics @Inject constructor(
    private val clock: Clock,
    private val writer: BrandProductSearchIndexElasticsearchWriter,
) {
    fun create(
        indexedProducts: List<IndexedProduct>,
        updateScopes: Set<IndexUpdateRequest.UpdateScope>,
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        mode: IndexRefreshMode,
        aliasOverrides: List<Alias> = listOf(),
    ) {
        if (indexedProducts.isEmpty()) return

        recordLatencyMetrics(
            eventTimestampMillis = eventTimestampMillis,
            jobProcessingStartTimeMillis = jobProcessingStartTimeMillis,
            operationType = ElasticsearchOperationType.CREATE,
            updateScopes = updateScopes,
            mode = mode,
        )

        writer.create(
            indexedProducts = indexedProducts,
            forceFlush = mode == IndexRefreshMode.SYNC,
            aliasOverrides = aliasOverrides,
        )
    }

    fun update(
        indexableUpdateProducts: List<IndexableUpdateProduct>,
        updateScopes: Set<IndexUpdateRequest.UpdateScope>,
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        mode: IndexRefreshMode,
    ) {
        if (indexableUpdateProducts.isEmpty()) return

        recordLatencyMetrics(
            eventTimestampMillis = eventTimestampMillis,
            jobProcessingStartTimeMillis = jobProcessingStartTimeMillis,
            operationType = ElasticsearchOperationType.UPDATE,
            updateScopes = updateScopes,
            mode = mode,
        )

        writer.update(
            indexableUpdateProducts = indexableUpdateProducts,
            forceFlush = mode == IndexRefreshMode.SYNC,
        )
    }

    fun delete(
        productTokens: List<Token<PRODUCT>>,
        updateScopes: Set<IndexUpdateRequest.UpdateScope>,
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        mode: IndexRefreshMode,
    ) {
        if (productTokens.isEmpty()) return

        recordLatencyMetrics(
            eventTimestampMillis = eventTimestampMillis,
            jobProcessingStartTimeMillis = jobProcessingStartTimeMillis,
            operationType = ElasticsearchOperationType.DELETE,
            updateScopes = updateScopes,
            mode = mode,
        )

        writer.delete(
            productTokens = productTokens,
            forceFlush = mode == IndexRefreshMode.SYNC,
        )
    }

    fun refreshIndex() {
        writer.refreshIndex()
    }

    private fun recordLatencyMetrics(
        eventTimestampMillis: Long,
        jobProcessingStartTimeMillis: Long,
        operationType: ElasticsearchOperationType,
        updateScopes: Set<IndexUpdateRequest.UpdateScope>,
        mode: IndexRefreshMode,
    ) {
        val esRequestTimeMillis = clock.currentTimeMillis()
        val eventToEsLatency = esRequestTimeMillis - eventTimestampMillis
        val jobProcessingToEsLatency = esRequestTimeMillis - jobProcessingStartTimeMillis

        for (scope in updateScopes) {
            // Record total end-to-end latency
            CatalogsBrandProductSearchElasticsearchLatencyEventMetric.record(
                eventToEsLatency,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.OPERATION_TYPE withValue operationType,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.UPDATE_SCOPE withValue scope,
                CatalogsBrandProductSearchElasticsearchLatencyEventMetric.Labels.INDEX_REFRESH_MODE withValue mode,
            )

            // Record processing overhead latency
            CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.record(
                jobProcessingToEsLatency,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.OPERATION_TYPE
                    withValue operationType,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.UPDATE_SCOPE
                    withValue scope,
                CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric.Labels.INDEX_REFRESH_MODE
                    withValue mode,
            )
        }
    }
}
