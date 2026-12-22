package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksSelectDurationMetric : LongDistributionMetric<CriticalRestocksSelectDurationMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.select.duration",
        description = "Time from the start of the homepage Critical Restocks selection to the stage where it " +
            "stopped, so latency can be compared across the selection's exits.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.EXIT_STAGE),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksSelectDurationMetric>() {
        val EXIT_STAGE = enumLabel<CriticalRestocksStage>(
            name = "exit_stage",
            description = "The stage at which the selection returned.",
        )
    }
}
