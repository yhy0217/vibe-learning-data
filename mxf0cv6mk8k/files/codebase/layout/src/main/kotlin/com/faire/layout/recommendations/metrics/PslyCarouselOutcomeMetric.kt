package com.faire.layout.recommendations.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object PslyCarouselOutcomeMetric : LongCounterMetric<PslyCarouselOutcomeMetric>(
    MetricDefinition(
        name = "faire.layout.psly.carousel.outcome",
        description = "Outcome of every Popular with Stores Like Yours carousel evaluation for a treatment retailer.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.RECOMMENDATIONS_INFRASTRUCTURE,
        labels = listOf(Labels.SURFACE, Labels.OUTCOME),
    ),
) {
    enum class Outcome {
        GNN_SERVED,
        TOO_FEW_PRODUCTS,
        SEARCH_TIMEOUT,
        SEARCH_ERROR,
    }

    object Labels : MetricLabels<PslyCarouselOutcomeMetric>() {
        val SURFACE = enumLabel<PslySurface>("surface")
        val OUTCOME = enumLabel<Outcome>("outcome")
    }
}
