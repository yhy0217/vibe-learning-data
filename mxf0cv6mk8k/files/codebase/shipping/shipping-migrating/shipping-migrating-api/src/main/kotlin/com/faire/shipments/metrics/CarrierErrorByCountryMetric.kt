package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.metrics.ShipmentMetrics.CarrierMessageApiSource

object CarrierErrorByCountryMetric : LongCounterMetric<CarrierErrorByCountryMetric>(
    MetricDefinition(
        name = "faire.shipments.ship_with_faire.carrier_error_by_country",
        description = "Counts carrier errors received from shipping providers by ships-from country",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.PROVIDER,
            Labels.API_SOURCE,
            Labels.SHIPS_FROM_COUNTRY,
        ),
    ),
) {
    object Labels : MetricLabels<CarrierErrorByCountryMetric>() {
        val PROVIDER = Labels.stringLabel(
            name = "provider",
            description = "Shipping provider name",
        )

        val API_SOURCE = Labels.enumLabel<CarrierMessageApiSource>(
            name = "api_source",
            description = "The source API that received the carrier message",
        )

        val SHIPS_FROM_COUNTRY = Labels.enumLabel<ISO3166Alpha3>(
            name = "ships_from_country",
            description = "Country the shipment ships from",
        )
    }
}
