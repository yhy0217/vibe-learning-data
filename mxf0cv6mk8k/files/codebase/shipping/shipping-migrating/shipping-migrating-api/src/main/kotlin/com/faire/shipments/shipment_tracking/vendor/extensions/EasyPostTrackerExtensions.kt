package com.faire.shipments.shipment_tracking.vendor.extensions

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.easypost.EasyPostCarrierDetail
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.easypost.EasyPostTrackingLocation
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrierDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingLocation
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.toShipmentTrackingCarrier
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

fun EasyPostTracker.toShipmentTracker(): ShipmentTracker {
    return ShipmentTracker(
        trackingCode = tracking_code,
        vendorTrackerId = id,
        vendorShipmentId = shipment_id,
        estimatedDeliveryDate = est_delivery_date,
        trackingUrl = public_url,
        shipmentWeight = weight,
        carrier = toShipmentTrackingCarrier(),
        vendor = ShipmentTracker.ShipmentTrackingVendor.EASY_POST,
        trackingDetails = tracking_details.toShipmentTrackingDetails(),
        carrierDetail = carrier_detail?.toShipmentTrackingCarrierDetail(),
        status = status?.toTrackingStatus(),
    )
}

fun EasyPostTracker.toShipmentTrackingCarrier(): ShipmentTrackingCarrier {
    return ShipmentCarrier.fromEasyPostString(carrier)
        ?.toShipmentTrackingCarrier()
        ?: SHIPMENT_TRACKING_CARRIER_UNKNOWN
}

fun List<EasyPostTrackingDetail>.toShipmentTrackingDetails(): List<ShipmentTrackingDetail> {
    return this.map { trackingDetail ->
        ShipmentTrackingDetail(
            message = trackingDetail.message,
            status = trackingDetail.status?.toTrackingStatus(),
            updatedAt = trackingDetail.datetime,
            trackingSource = trackingDetail.source,
            location = trackingDetail.tracking_location?.toShipmentTrackingLocation(),

        )
    }
}

fun EasyPostTracker.Status.toTrackingStatus(): TrackingStatus {
    return when (this) {
        EasyPostTracker.Status.unknown -> TrackingStatus.UNKNOWN
        EasyPostTracker.Status.pre_transit -> TrackingStatus.PRE_TRANSIT
        EasyPostTracker.Status.in_transit -> TrackingStatus.IN_TRANSIT
        EasyPostTracker.Status.out_for_delivery -> TrackingStatus.OUT_FOR_DELIVERY
        EasyPostTracker.Status.delivered -> TrackingStatus.DELIVERED
        EasyPostTracker.Status.available_for_pickup -> TrackingStatus.AVAILABLE_FOR_PICKUP
        EasyPostTracker.Status.return_to_sender -> TrackingStatus.RETURN_TO_SENDER
        EasyPostTracker.Status.failure -> TrackingStatus.FAILURE
        EasyPostTracker.Status.cancelled -> TrackingStatus.CANCELLED
        EasyPostTracker.Status.error -> TrackingStatus.ERROR
    }
}

fun EasyPostCarrierDetail.toShipmentTrackingCarrierDetail(): ShipmentTrackingCarrierDetail {
    return ShipmentTrackingCarrierDetail(
        service = service,
        containerType = container_type,
        estimatedDeliveryDateLocal = est_delivery_date_local,
        estimatedDeliveryTimeLocal = est_delivery_time_local,
        originLocation = origin_location,
        originTrackingLocation = origin_tracking_location?.toShipmentTrackingLocation(),
        destinationLocation = destination_location,
        destinationTrackingLocation = destination_tracking_location?.toShipmentTrackingLocation(),
        guaranteedDeliveryDate = guaranteed_delivery_date,
        alternateIdentifier = alternate_identifier,
        initialDeliveryAttempt = initial_delivery_attempt,
    )
}

fun EasyPostTrackingLocation.toShipmentTrackingLocation(): ShipmentTrackingLocation {
    return ShipmentTrackingLocation(
        city = city,
        state = state,
        countryCode = country,
        postalCode = zip,
    )
}

fun EasyPostTrackingDetail.getValidUpdatedAt(
    now: DateTime,
    shipmentToken: Token<SHIPMENT>,
): DateTime {
    // EasyPost bugs can give dates way in the future.
    val parsedDateTime = DateTime.parse(datetime)

    return if (parsedDateTime.isAfter(now)) {
        logger.warn("Future $status date: $parsedDateTime for [shipmentToken=$shipmentToken]. Defaulting to [now=$now].")
        now
    } else {
        parsedDateTime
    }
}
