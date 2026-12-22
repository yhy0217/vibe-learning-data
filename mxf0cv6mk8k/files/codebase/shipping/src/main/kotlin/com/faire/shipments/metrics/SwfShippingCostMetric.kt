package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

/**
 * Sum of SwF retailer-currency shipping costs converted to USD cents.
 * Uses the legacy metric name (allowlisted in `MetricValidations.LEGACY_METRIC_NAMES`) to preserve
 * existing dashboards and alerts.
 */
internal object SwfShippingCostMetric : LongCounterMetric<SwfShippingCostMetric>(
    MetricDefinition(
        name = "shipping.cost",
        description = "Sum of SwF retailer-currency shipping costs converted to USD cents.",
        unit = MetricUnit.CENT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(),
    ),
)
