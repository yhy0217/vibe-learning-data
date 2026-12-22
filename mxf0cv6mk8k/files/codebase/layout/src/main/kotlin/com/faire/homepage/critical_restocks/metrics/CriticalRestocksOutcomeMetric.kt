package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksOutcomeMetric : LongCounterMetric<CriticalRestocksOutcomeMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.outcome",
        description = "Why the homepage Critical Restocks selection did or did not admit a retailer. Recorded " +
            "exactly once per selection, so the non-admitted slices of the experiment population stay measurable.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "The selection's result, or the reason it stopped; exactly one is recorded per selection.",
        )
    }

    enum class Outcome {
        ADMITTED,
        BELOW_GATE,
        BELOW_MIN_BRANDS,
        DISABLED,
        POS_LINKED,
        SCORE_UNAVAILABLE,
        NO_SCORES,
        SCORE_STALE,
        ERROR,
    }
}
