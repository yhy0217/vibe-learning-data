package com.faire.shipments.metrics

import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.ShipmentCarrier
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShipmentMetrics @Inject constructor() {
    enum class ShipmentEvent {
        CARRIER_RATE_ERROR_RECEIVED,
        SWF_ORDER_PURCHASED,
        SWF_RATES_REQUESTED,
        PICKUP_RATE_REQUESTED,
        PICKUP_CREATED,
        PICKUP_CANCELLED,
    }

    /**
     * The source of the carrier message. This lets us split up datadog
     * charts based on which API we were calling when we got the message.
     */
    enum class CarrierMessageApiSource {
        CREATE_ORDER,
        BUY_ORDER,
        CREATE_END_SHIPPER,
        UPDATE_END_SHIPPER,
        REFUND_SHIPMENT,
        INSURE_SHIPMENT,
        CREATE_CARRIER_ACCOUNT,
    }

    fun recordCarrierMessage(
        shippingProvider: ShipmentCarrier?,
        carrierMessage: String,
        apiSource: CarrierMessageApiSource,
        shipsFromCountry: ISO3166Alpha3?,
    ) {
        val provider = shippingProvider?.name ?: "UNKNOWN"
        val shipsFromCountryValue = shipsFromCountry ?: ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN

        CarrierRateErrorReceivedMetric.increment(
            CarrierRateErrorReceivedMetric.Labels.PROVIDER withValue provider,
            CarrierRateErrorReceivedMetric.Labels.MESSAGE withValue carrierMessage,
            CarrierRateErrorReceivedMetric.Labels.API_SOURCE withValue apiSource,
        )
        CarrierErrorByCountryMetric.increment(
            CarrierErrorByCountryMetric.Labels.PROVIDER withValue provider,
            CarrierErrorByCountryMetric.Labels.API_SOURCE withValue apiSource,
            CarrierErrorByCountryMetric.Labels.SHIPS_FROM_COUNTRY withValue shipsFromCountryValue,
        )
    }

    /** Records SWF order-purchase duration metrics. */
    fun recordOrderPurchase(
        shippingProvider: ShipmentCarrier?,
        country: ISO3166Alpha3?,
        apiVersion: ShipmentApiVersion,
        parcelCount: Int,
        durationMillis: Long,
    ) {
        val provider = shippingProvider?.name ?: "UNKNOWN"
        val countryValue = country ?: ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN
        val parcelCountBucket = ParcelCountBucket.from(parcelCount)

        SwfOrderPurchasedDurationMetric.record(
            durationMillis,
            SwfOrderPurchasedDurationMetric.Labels.PROVIDER withValue provider,
            SwfOrderPurchasedDurationMetric.Labels.API withValue apiVersion,
            SwfOrderPurchasedDurationMetric.Labels.SHIPS_FROM_COUNTRY withValue countryValue,
            SwfOrderPurchasedDurationMetric.Labels.PARCEL_COUNT_BUCKET withValue parcelCountBucket,
        )
    }

    /** Records SWF rate-request counter and duration metrics. */
    fun recordRateResult(
        hasRates: Boolean,
        country: ISO3166Alpha3?,
        apiVersion: ShipmentApiVersion,
        parcelCount: Int,
        durationMillis: Long,
    ) {
        val countryValue = country ?: ISO3166Alpha3.ISO3166ALPHA3_UNKNOWN
        val parcelCountBucket = ParcelCountBucket.from(parcelCount)

        SwfRatesRequestedMetric.increment(
            SwfRatesRequestedMetric.Labels.HAS_RATES withValue hasRates,
            SwfRatesRequestedMetric.Labels.API withValue apiVersion,
            SwfRatesRequestedMetric.Labels.SHIPS_FROM_COUNTRY withValue countryValue,
        )
        SwfRatesRequestedDurationMetric.record(
            durationMillis,
            SwfRatesRequestedDurationMetric.Labels.HAS_RATES withValue hasRates,
            SwfRatesRequestedDurationMetric.Labels.API withValue apiVersion,
            SwfRatesRequestedDurationMetric.Labels.SHIPS_FROM_COUNTRY withValue countryValue,
            SwfRatesRequestedDurationMetric.Labels.PARCEL_COUNT_BUCKET withValue parcelCountBucket,
        )
    }

    companion object {
        enum class ShipmentApiVersion {
            UNKNOWN,
            V2,
            V3,
        }
    }
}
