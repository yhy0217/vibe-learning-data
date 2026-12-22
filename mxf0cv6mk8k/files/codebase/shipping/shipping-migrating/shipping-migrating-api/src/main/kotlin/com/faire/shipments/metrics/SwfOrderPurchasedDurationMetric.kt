package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.metrics.ShipmentMetrics.Companion.ShipmentApiVersion

/** Duration metric for SWF order-purchase monitoring and latency investigations. */
object SwfOrderPurchasedDurationMetric : LongDistributionMetric<SwfOrderPurchasedDurationMetric>(
    MetricDefinition(
        name = "faire.shipments.ship_with_faire.swf_order_purchased.duration",
        description = "Duration of Ship with Faire order purchases",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.PROVIDER,
            Labels.API,
            Labels.SHIPS_FROM_COUNTRY,
            Labels.PARCEL_COUNT_BUCKET,
        ),
    ),
) {
    object Labels : MetricLabels<SwfOrderPurchasedDurationMetric>() {
        val PROVIDER = Labels.stringLabel(
            name = "provider",
            description = "Shipping provider name",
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
            description = "Number of parcels purchased, bucketed to keep cardinality bounded",
        )
    }
}
