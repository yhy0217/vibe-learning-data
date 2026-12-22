package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts when the SwF retailer-currency shipping cost reaches or exceeds the brand-order cap.
 * Uses the legacy metric name (allowlisted in `MetricValidations.LEGACY_METRIC_NAMES`) to preserve
 * existing dashboards and alerts.
 */
internal object SwfShippingReachedCapMetric : LongCounterMetric<SwfShippingReachedCapMetric>(
    MetricDefinition(
        name = "shipping.reached_cap.total",
        description = "Counts SwF buy-rate calls where the retailer-currency cost reached the cap.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(),
    ),
)
