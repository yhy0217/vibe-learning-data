package com.faire.layout.exclusivity.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object ExclusivityAreaBlockUnresolvedMetric : LongCounterMetric<ExclusivityAreaBlockUnresolvedMetric>(
    MetricDefinition(
        name = "faire.exclusivity.area_block.unresolved",
        description = "Counts exclusivity area-block reads that could not resolve the retailer, so the " +
            "producer failed open and reported no blocked brands.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.EXCLUSIVITY,
        labels = listOf(),
    ),
)
