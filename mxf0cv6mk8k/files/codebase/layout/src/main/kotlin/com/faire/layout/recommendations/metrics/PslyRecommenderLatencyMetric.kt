package com.faire.layout.recommendations.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object PslyRecommenderLatencyMetric : LongDistributionMetric<PslyRecommenderLatencyMetric>(
    MetricDefinition(
        name = "faire.layout.psly.recommender.latency",
        description = "Time to fetch the recommended products for the Popular with Stores Like Yours carousel, " +
            "by arm and surface. Excludes the eligibility lookup and the availability filter.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.RECOMMENDATIONS_INFRASTRUCTURE,
        labels = listOf(Labels.ARM, Labels.SURFACE),
    ),
) {
    object Labels : MetricLabels<PslyRecommenderLatencyMetric>() {
        val ARM = enumLabel<PslyArm>("arm")
        val SURFACE = enumLabel<PslySurface>("surface")
    }
}
