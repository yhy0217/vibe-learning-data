package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksFeedDedupOutcomeMetric : LongCounterMetric<CriticalRestocksFeedDedupOutcomeMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.feed_dedup",
        description = "Whether page 1 of the homepage Ideas For You feed was asked to drop the Critical Restocks " +
            "carousel's products, and why not when it wasn't. Recorded once per page-1 feed request.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksFeedDedupOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the feed filtered the carousel's products, or why it did not.",
        )
    }

    enum class Outcome {
        FILTERED,
        NOT_FILTERED,
        TIMEOUT,
        ERROR,
    }
}
