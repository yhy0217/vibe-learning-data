package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.api.ShipmentPickupCarrier

internal object PickupFailedMetric : LongCounterMetric<PickupFailedMetric>(
    MetricDefinition(
        name = "faire.shipments.pickups.pickup_failed",
        description = "Counts pickup creations and cancellations that the carrier failed or rejected",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.PICKUP_COUNTRY,
            Labels.PICKUP_CARRIER,
            Labels.OPERATION,
        ),
    ),
) {
    enum class Operation {
        CREATE,
        CANCEL,
    }

    object Labels : MetricLabels<PickupFailedMetric>() {
        val PICKUP_COUNTRY = Labels.enumLabel<ISO3166Alpha3>(
            name = "pickup_country",
            description = "Country where pickup is requested",
        )

        val PICKUP_CARRIER = Labels.enumLabel<ShipmentPickupCarrier>(
            name = "pickup_carrier",
            description = "Carrier for the pickup",
        )

        val OPERATION = Labels.enumLabel<Operation>(
            name = "operation",
            description = "The pickup operation that failed",
        )
    }
}
