package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm

internal object CriticalRestocksAdmittedMetric : LongCounterMetric<CriticalRestocksAdmittedMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.admitted",
        description = "Homepage Critical Restocks selections that passed every gate, by experiment arm. Both arms " +
            "record it; control renders no carousel.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.ARM),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksAdmittedMetric>() {
        val ARM = enumLabel<Arm>(
            name = "arm",
            description = "The retailer's experiment arm.",
        )
    }
}
