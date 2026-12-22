package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksSelectTimeoutMetric : LongCounterMetric<CriticalRestocksSelectTimeoutMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.select.timeout",
        description = "Homepage Critical Restocks selections where a read hit its producer timeout, by stage, " +
            "to tell which read needs a longer timeout or a faster query.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.STAGE),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksSelectTimeoutMetric>() {
        val STAGE = enumLabel<CriticalRestocksStage>(
            name = "stage",
            description = "The selection stage whose read timed out.",
        )
    }
}
