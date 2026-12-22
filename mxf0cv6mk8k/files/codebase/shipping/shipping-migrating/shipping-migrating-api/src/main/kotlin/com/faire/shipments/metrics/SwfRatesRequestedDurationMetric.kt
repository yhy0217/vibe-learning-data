package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.metrics.ShipmentMetrics.Companion.ShipmentApiVersion

/**
 * Duration of Ship with Faire rate requests. Emitted alongside [SwfRatesRequestedMetric] with
 * [Labels.PARCEL_COUNT_BUCKET] for latency analysis.
 */
object SwfRatesRequestedDurationMetric : LongDistributionMetric<SwfRatesRequestedDurationMetric>(
    MetricDefinition(
        name = "faire.shipments.ship_with_faire.swf_rates_requested.duration",
        description = "Duration of Ship with Faire rate requests",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.HAS_RATES,
            Labels.API,
            Labels.SHIPS_FROM_COUNTRY,
            Labels.PARCEL_COUNT_BUCKET,
        ),
    ),
) {
    object Labels : MetricLabels<SwfRatesRequestedDurationMetric>() {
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

        val PARCEL_COUNT_BUCKET = Labels.enumLabel<ParcelCountBucket>(
            name = "parcel_count_bucket",
            description = "Number of parcels in the request, bucketed to keep cardinality bounded",
        )
    }
}
