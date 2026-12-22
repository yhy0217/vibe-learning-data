package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource

object CarrierRateErrorReceivedMetric : LongCounterMetric<CarrierRateErrorReceivedMetric>(
    MetricDefinition(
        name = "faire.shipments.ship_with_faire.carrier_rate_error_received",
        description = "Counts carrier rate errors received from shipping providers",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.PROVIDER,
            Labels.MESSAGE,
            Labels.API_SOURCE,
        ),
    ),
) {
    object Labels : MetricLabels<CarrierRateErrorReceivedMetric>() {
        val PROVIDER = Labels.stringLabel(
            name = "provider",
            description = "Shipping provider name",
        )

        val MESSAGE = Labels.stringLabel(
            name = "message",
            description = "Carrier error message",
        )

        val API_SOURCE = Labels.enumLabel<CarrierMessageApiSource>(
            name = "api_source",
            description = "The source API that received the carrier message",
        )
    }
}
