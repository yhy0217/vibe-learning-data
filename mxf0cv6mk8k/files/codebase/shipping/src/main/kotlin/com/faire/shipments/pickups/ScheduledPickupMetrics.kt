package com.faire.shipments.pickups

import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.shipments.metrics.PickupCancelledMetric
import com.faire.shipments.metrics.PickupCreatedMetric
import com.faire.shipments.metrics.PickupFailedMetric
import com.faire.shipments.metrics.PickupRateRequestedMetric
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ScheduledPickupMetrics @Inject constructor() {
    fun recordPickupRateRequested(
        pickupCountry: ISO3166Alpha3?,
        pickupCarrier: ShipmentPickupCarrier,
        pickupRateCurrency: String?,
    ) {
        val country = pickupCountry ?: ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN
        val currency = pickupRateCurrency?.let { CurrencyUnit.valueOf(it) }
            ?: CurrencyUnit.CURRENCY_UNIT_UNKNOWN

        PickupRateRequestedMetric.increment(
            PickupRateRequestedMetric.Labels.PICKUP_COUNTRY withValue country,
            PickupRateRequestedMetric.Labels.PICKUP_CARRIER withValue pickupCarrier,
            PickupRateRequestedMetric.Labels.PICKUP_RATE_CURRENCY withValue currency,
        )
    }

    fun recordPickupCreated(
        pickupCountry: ISO3166Alpha3?,
        pickupCarrier: ShipmentPickupCarrier,
        pickupRateCurrency: String?,
    ) {
        val country = pickupCountry ?: ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN
        val currency = pickupRateCurrency?.let { CurrencyUnit.valueOf(it) }
            ?: CurrencyUnit.CURRENCY_UNIT_UNKNOWN

        PickupCreatedMetric.increment(
            PickupCreatedMetric.Labels.PICKUP_COUNTRY withValue country,
            PickupCreatedMetric.Labels.PICKUP_CARRIER withValue pickupCarrier,
            PickupCreatedMetric.Labels.PICKUP_RATE_CURRENCY withValue currency,
        )
    }

    fun recordPickupCancelled(
        pickupCountry: ISO3166Alpha3?,
        pickupCarrier: ShipmentPickupCarrier?,
    ) {
        val country = pickupCountry ?: ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN
        val carrier = pickupCarrier ?: ShipmentPickupCarrier.SHIPMENT_PICKUP_CARRIER_UNKNOWN

        PickupCancelledMetric.increment(
            PickupCancelledMetric.Labels.PICKUP_COUNTRY withValue country,
            PickupCancelledMetric.Labels.PICKUP_CARRIER withValue carrier,
        )
    }

    fun recordPickupFailed(
        pickupCountry: ISO3166Alpha3?,
        pickupCarrier: ShipmentPickupCarrier?,
        operation: PickupFailedMetric.Operation,
    ) {
        val country = pickupCountry ?: ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN
        val carrier = pickupCarrier ?: ShipmentPickupCarrier.SHIPMENT_PICKUP_CARRIER_UNKNOWN

        PickupFailedMetric.increment(
            PickupFailedMetric.Labels.PICKUP_COUNTRY withValue country,
            PickupFailedMetric.Labels.PICKUP_CARRIER withValue carrier,
            PickupFailedMetric.Labels.OPERATION withValue operation,
        )
    }
}
