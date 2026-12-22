package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksDlv2DurationMetric : LongDistributionMetric<CriticalRestocksDlv2DurationMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.dlv2.duration",
        description = "Time the homepage Critical Restocks DLV2 scoring took end to end, including building the " +
            "ranking context and waiting for every inference batch. Recorded even when it ran past the producer " +
            "timeout, so the full distribution shows how much a shorter timeout would cut.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksDlv2DurationMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the scoring returned scores or failed.",
        )
    }

    enum class Outcome {
        SCORED,
        FAILED,
    }
}
