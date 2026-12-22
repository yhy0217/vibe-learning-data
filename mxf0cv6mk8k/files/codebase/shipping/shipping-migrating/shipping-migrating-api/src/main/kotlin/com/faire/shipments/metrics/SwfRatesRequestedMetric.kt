package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.metrics.ShipmentMetrics.Companion.ShipmentApiVersion

/**
 * Counts Ship with Faire rate requests. Emitted alongside [SwfRatesRequestedDurationMetric]; use the
 * counter for request volume and the duration metric for latency analysis.
 */
object SwfRatesRequestedMetric : LongCounterMetric<SwfRatesRequestedMetric>(
    MetricDefinition(
        name = "faire.shipments.ship_with_faire.swf_rates_requested",
        description = "Counts Ship with Faire rate requests",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.HAS_RATES,
            Labels.API,
            Labels.SHIPS_FROM_COUNTRY,
        ),
    ),
) {
    object Labels : MetricLabels<SwfRatesRequestedMetric>() {
        val HAS_RATES = Labels.booleanLabel(
            name = "has_rates",
            description = "Whether rates were returned for the request",
        )

        val API = Labels.enumLabel<ShipmentApiVersion>(
            name = "api",
            description = "Shipment API version",
        )

        val SHIPS_FROM_COUNTRY = Labels.enumLabel<ISO3166Alpha3>(
            name = "ships_from_country",
            description = "Country the shipment originates from",
        )
    }
}
