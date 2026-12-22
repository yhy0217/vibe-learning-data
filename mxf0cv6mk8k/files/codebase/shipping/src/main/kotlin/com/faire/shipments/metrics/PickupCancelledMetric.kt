package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.api.ShipmentPickupCarrier

internal object PickupCancelledMetric : LongCounterMetric<PickupCancelledMetric>(
    MetricDefinition(
        name = "faire.shipments.pickups.pickup_cancelled",
        description = "Counts shipment pickups cancelled",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.PICKUP_COUNTRY,
            Labels.PICKUP_CARRIER,
        ),
    ),
) {
    object Labels : MetricLabels<PickupCancelledMetric>() {
        val PICKUP_COUNTRY = Labels.enumLabel<ISO3166Alpha3>(
            name = "pickup_country",
            description = "Country where pickup was cancelled",
        )

        val PICKUP_CARRIER = Labels.enumLabel<ShipmentPickupCarrier>(
            name = "pickup_carrier",
            description = "Carrier for the pickup",
        )
    }
}
