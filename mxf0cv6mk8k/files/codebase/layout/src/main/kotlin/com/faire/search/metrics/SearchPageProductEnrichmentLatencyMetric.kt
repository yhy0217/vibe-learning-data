package com.faire.search.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SearchPageProductEnrichmentLatencyMetric :
    LongDistributionMetric<SearchPageProductEnrichmentLatencyMetric>(
        MetricDefinition(
            name = "faire.layout.search_page.product_enrichment.latency",
            description = "Wall time from when the validated search page request is handed to the fetcher " +
                "until a stage on the unary or search-stream path. UNARY_ENRICHMENT_START and STREAMING_ENRICHMENT_START mark when " +
                "post-search enrichment begins and should match. UNARY_COMPLETE is the unary response. " +
                "STREAM_FIRST_EVENT is the first-12 tiles event and STREAM_COMPLETE is the remainder event. " +
                "Mobile app requests are not recorded. is_page_one separates the first results page from later pagination.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.SEARCH,
            labels = listOf(Labels.STAGE, Labels.IS_PAGE_ONE),
        ),
    ) {
    enum class Stage {
        UNARY_ENRICHMENT_START,
        UNARY_COMPLETE,
        STREAMING_ENRICHMENT_START,
        STREAM_FIRST_EVENT,
        STREAM_COMPLETE,
    }

    object Labels : MetricLabels<SearchPageProductEnrichmentLatencyMetric>() {
        val STAGE = enumLabel<Stage>(
            name = "stage",
            description = "Which point on the unary or search-stream path the elapsed time is measured against.",
        )
        val IS_PAGE_ONE = booleanLabel(
            name = "is_page_one",
            description = "Whether the request is for the first results page rather than a later page.",
        )
    }
}
