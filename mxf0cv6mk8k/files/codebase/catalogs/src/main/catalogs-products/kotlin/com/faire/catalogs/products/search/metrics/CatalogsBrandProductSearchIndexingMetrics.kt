package com.faire.catalogs.products.search.metrics

import com.faire.catalogs.products.search.indexer.IndexRefreshMode
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Tracks the total end-to-end latency from event detection to Elasticsearch request.
 * This measures the complete pipeline latency.
 */
internal object CatalogsBrandProductSearchElasticsearchLatencyEventMetric :
    LongDistributionMetric<CatalogsBrandProductSearchElasticsearchLatencyEventMetric>(
        MetricDefinition(
            name = "faire.catalogs.brand_product_search.elasticsearch_latency_event",
            description = "Total latency from Hibernate event detection to Elasticsearch request",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.BRAND_PORTAL_SEARCH,
            labels = listOf(
                Labels.OPERATION_TYPE,
                Labels.UPDATE_SCOPE,
                Labels.INDEX_REFRESH_MODE,
            ),
        ),
    ) {
    object Labels : MetricLabels<CatalogsBrandProductSearchElasticsearchLatencyEventMetric>() {
        val OPERATION_TYPE = enumLabel<ElasticsearchOperationType>("operation_type")
        val UPDATE_SCOPE = enumLabel<IndexUpdateRequest.UpdateScope>("update_scope")
        val INDEX_REFRESH_MODE = enumLabel<IndexRefreshMode>("index_refresh_mode")
    }
}

/**
 * Tracks the processing overhead latency from job start to Elasticsearch request.
 * This measures how long the actual processing takes.
 */
internal object CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric :
    LongDistributionMetric<CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric>(
        MetricDefinition(
            name = "faire.catalogs.brand_product_search.job_processing_to_elasticsearch_latency",
            description = "Latency from job processing start to Elasticsearch request",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.BRAND_PORTAL_SEARCH,
            labels = listOf(
                Labels.OPERATION_TYPE,
                Labels.UPDATE_SCOPE,
                Labels.INDEX_REFRESH_MODE,
            ),
        ),
    ) {
    object Labels : MetricLabels<CatalogsBrandProductSearchJobProcessingToElasticsearchLatencyMetric>() {
        val OPERATION_TYPE = enumLabel<ElasticsearchOperationType>("operation_type")
        val UPDATE_SCOPE = enumLabel<IndexUpdateRequest.UpdateScope>("update_scope")
        val INDEX_REFRESH_MODE = enumLabel<IndexRefreshMode>("index_refresh_mode")
    }
}

/**
 * Enum for the type of Elasticsearch operation being performed.
 */
internal enum class ElasticsearchOperationType {
    CREATE,
    UPDATE,
    DELETE,
}

/**
 * Counts shadow comparisons between the new build-from-proto + augment indexing pipeline and the legacy
 * calculator refresh. Emitted inline on the request thread for synchronously refreshed creates and updates: the
 * delete decision is compared on every one, the document on a sampled fraction of those both sides index. Used to
 * validate parity before cutting the create/update sync path over to the new pipeline.
 */
internal object CatalogsBrandProductSearchShadowComparisonMetric :
    LongCounterMetric<CatalogsBrandProductSearchShadowComparisonMetric>(
        MetricDefinition(
            name = "faire.catalogs.brand_product_search.shadow_comparison",
            description = "New indexing pipeline vs calculator document shadow comparison result",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.BRAND_PORTAL_SEARCH,
            labels = listOf(
                Labels.OPERATION,
                Labels.RESULT,
            ),
        ),
    ) {
    object Labels : MetricLabels<CatalogsBrandProductSearchShadowComparisonMetric>() {
        val OPERATION = enumLabel<ShadowComparisonOperation>("operation")
        val RESULT = enumLabel<ShadowComparisonResult>("result")
    }
}

/**
 * Counts dropped brand product search index updates: the async fallback enqueue threw, so the product write
 * committed with no index update landing. Labeled by [AsyncFallbackTrigger] with why the write fell back to the
 * async path in the first place, so a spike is attributable to its cause.
 *
 * Emitted unthrottled (one increment per drop) so every dropped update is counted and alertable, unlike the
 * accompanying throttled log which collapses many drops into a single line during a job-queue outage.
 */
internal object CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric :
    LongCounterMetric<CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric>(
        MetricDefinition(
            name = "faire.catalogs.brand_product_search.async_fallback_enqueue_failure",
            description = "Async fallback enqueue failed, dropping the index update; labeled by why the write fell back to async",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.BRAND_PORTAL_SEARCH,
            labels = listOf(
                Labels.TRIGGER,
            ),
        ),
    ) {
    object Labels : MetricLabels<CatalogsBrandProductSearchAsyncFallbackEnqueueFailureMetric>() {
        val TRIGGER = enumLabel<AsyncFallbackTrigger>("trigger")
    }
}

/**
 * Why a synchronous brand product write fell back to enqueuing the async index job.
 *
 * [SYNC_REFRESH_FAILED] the synchronous Elasticsearch refresh threw. [SOURCE_NOT_SYNCHRONOUS] the source was no
 * longer sync-enabled by the time the post-commit refresh ran, after the listener had already suppressed the async
 * job for it.
 */
internal enum class AsyncFallbackTrigger {
    SYNC_REFRESH_FAILED,
    SOURCE_NOT_SYNCHRONOUS,
}

/**
 * The ProductManager operation whose index document is being shadow-compared.
 */
internal enum class ShadowComparisonOperation {
    CREATE,
    UPDATE,
}

/**
 * Outcome of a shadow comparison.
 *
 * [MATCH]/[MISMATCH] compare the new pipeline's delete decision, and when both sides index the product its
 * document, against the calculator refresh. [ERROR] means the comparison itself threw; it is recorded rather than
 * propagated so shadow mode never affects the product write.
 */
internal enum class ShadowComparisonResult {
    MATCH,
    MISMATCH,
    ERROR,
}
