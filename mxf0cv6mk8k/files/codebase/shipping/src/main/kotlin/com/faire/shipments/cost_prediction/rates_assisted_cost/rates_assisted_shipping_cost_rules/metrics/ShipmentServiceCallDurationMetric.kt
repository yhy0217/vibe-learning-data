package com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShipmentServiceCallDurationMetric : LongDistributionMetric<ShipmentServiceCallDurationMetric>(
    MetricDefinition(
        name = "faire.model_easy_post_rates_rule.switcher.shipment_service_call.duration",
        description = "Duration of ShipmentService rate estimate calls " +
            "in the rates-assisted estimation path.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.SHIPPING,
        labels = listOf(Labels.INFERENCE_TYPE),
    ),
) {
    object Labels : MetricLabels<ShipmentServiceCallDurationMetric>() {
        val INFERENCE_TYPE = stringLabel("inference_type")
    }
}
