package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksFeedScoresCacheMetric : LongCounterMetric<CriticalRestocksFeedScoresCacheMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.feed_scores_cache",
        description = "Whether the home feed found the DLV2 scores the homepage stored for the Critical Restocks " +
            "carousel. Recorded once per page-1 feed request with DLV2 ranking on.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksFeedScoresCacheMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the stored scores were found, missing, or not read in time or at all. Redis read " +
                "errors count as misses because the cache client returns them as empty reads; see the cache's own " +
                "read outcome metric for those. Errors are other lookup failures, such as an unreadable value.",
        )
    }

    enum class Outcome {
        HIT,
        MISS,
        TIMEOUT,
        ERROR,
    }
}
