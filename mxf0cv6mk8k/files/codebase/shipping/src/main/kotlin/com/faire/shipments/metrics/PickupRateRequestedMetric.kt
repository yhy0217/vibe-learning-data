package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.api.ShipmentPickupCarrier

internal object PickupRateRequestedMetric : LongCounterMetric<PickupRateRequestedMetric>(
    MetricDefinition(
        name = "faire.shipments.pickups.pickup_rate_requested",
        description = "Counts shipment pickup rate requests",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.PICKUP_COUNTRY,
            Labels.PICKUP_CARRIER,
            Labels.PICKUP_RATE_CURRENCY,
        ),
    ),
) {
    object Labels : MetricLabels<PickupRateRequestedMetric>() {
        val PICKUP_COUNTRY = Labels.enumLabel<ISO3166Alpha3>(
            name = "pickup_country",
            description = "Country where pickup is requested",
        )

        val PICKUP_CARRIER = Labels.enumLabel<ShipmentPickupCarrier>(
            name = "pickup_carrier",
            description = "Carrier for the pickup",
        )

        val PICKUP_RATE_CURRENCY = Labels.enumLabel<CurrencyUnit>(
            name = "pickup_rate_currency",
            description = "Currency for the pickup rate",
        )
    }
}
