package com.faire.shipments

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CartsCalculateShippingCostEstimationMetric :
    LongDistributionMetric<CartsCalculateShippingCostEstimationMetric>(
        MetricDefinition(
            name = "faire.com.carts.shipping_cost_estimate_duration",
            description = "The duration for a shipping cost estimation in carts service.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.SHIPPING,

            labels = listOf(
                Labels.SEGMENT,
                Labels.IS_DEFERRED,
            ),
        ),
    ) {
    object Labels : MetricLabels<CartsCalculateShippingCostEstimationMetric>() {
        val SEGMENT = enumLabelOptional<SegmentsToMeasure>(
            name = "segment_name",
            description = "Name of the segment being timed.",
        )

        val IS_DEFERRED = booleanLabelOptional(
            name = "is_deferred",
            description = "Records whether the shipping cost estimation was deferred or not.",
        )
    }

    enum class SegmentsToMeasure {
        SHIPPING_COST_ESTIMATION,
    }
}
