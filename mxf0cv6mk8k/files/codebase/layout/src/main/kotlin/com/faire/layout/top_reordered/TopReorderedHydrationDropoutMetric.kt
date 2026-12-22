package com.faire.layout.top_reordered

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object TopReorderedHydrationDropoutMetric : LongDistributionMetric<TopReorderedHydrationDropoutMetric>(
    MetricDefinition(
        name = "faire.layout.top_reordered.hydration_dropouts",
        description = "Ranked products per Top Reordered List Page response that could not be shown as tiles",
        unit = MetricUnit.HIT,
        productArea = ProductArea.BADGES,
        labels = listOf(),
    ),
) {
    object Labels : MetricLabels<TopReorderedHydrationDropoutMetric>()
}
