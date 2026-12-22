package com.faire.carts.v2

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CartFetchSegmentationMetric : LongDistributionMetric<CartFetchSegmentationMetric>(
    MetricDefinition(
        name = "faire.carts.fetch.segmentation",
        description = "Track backend timing segments while fetching the cart",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.SEGMENT_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<CartFetchSegmentationMetric>() {
        val SEGMENT_NAME = stringLabel(
            name = "segment_name",
            description = "Name of the segment being timed.",
        )
    }
}
