package com.faire.shipments.shipment_tracking.vendor.extensions

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.easypost.EasyPostCarrierDetail
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTracker.Status.available_for_pickup
import com.faire.proto.easypost.EasyPostTracker.Status.cancelled
import com.faire.proto.easypost.EasyPostTracker.Status.delivered
import com.faire.proto.easypost.EasyPostTracker.Status.error
import com.faire.proto.easypost.EasyPostTracker.Status.failure
import com.faire.proto.easypost.EasyPostTracker.Status.in_transit
import com.faire.proto.easypost.EasyPostTracker.Status.out_for_delivery
import com.faire.proto.easypost.EasyPostTracker.Status.pre_transit
import com.faire.proto.easypost.EasyPostTracker.Status.return_to_sender
import com.faire.proto.easypost.EasyPostTracker.Status.unknown
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.easypost.EasyPostTrackingLocation
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrierDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingDetail
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingLocation
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentTrackingStates.VALID_SHIPMENT_TRACKING_STATES
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

fun ShipmentTracker.toEasyPostTracker(): EasyPostTracker {
    return EasyPostTracker(
        id = vendorTrackerId,
        tracking_code = trackingCode,
        status = status?.toEasyPostTrackerStatus(),
        weight = shipmentWeight,
        est_delivery_date = estimatedDeliveryDate,
        shipment_id = vendorShipmentId,
        carrier = ShipmentCarrier.fromShipmentTrackingCarrier(carrier)?.easyPostName,
        tracking_details = trackingDetails.toEasyPostTrackingDetails(),
        carrier_detail = carrierDetail?.toEasyPostCarrierDetail(),
        public_url = trackingUrl,
    )
}

fun List<ShipmentTrackingDetail>.toEasyPostTrackingDetails(): List<EasyPostTrackingDetail> {
    return this.map { detail ->
        EasyPostTrackingDetail(
            message = detail.message,
            status = detail.status?.toEasyPostTrackerStatus(),
            datetime = detail.updatedAt,
            source = detail.trackingSource,
            tracking_location = detail.location?.toEasyPostTrackingLocation(),

        )
    }
}

fun TrackingStatus.toEasyPostTrackerStatus(): EasyPostTracker.Status {
    return when (this) {
        TrackingStatus.UNKNOWN -> unknown
        TrackingStatus.PRE_TRANSIT -> pre_transit
        TrackingStatus.IN_TRANSIT -> in_transit
        TrackingStatus.OUT_FOR_DELIVERY -> out_for_delivery
        TrackingStatus.DELIVERED -> delivered
        TrackingStatus.AVAILABLE_FOR_PICKUP -> available_for_pickup
        TrackingStatus.RETURN_TO_SENDER -> return_to_sender
        TrackingStatus.FAILURE -> failure
        TrackingStatus.CANCELLED -> cancelled
        TrackingStatus.ERROR -> error
        TrackingStatus.UNDEFINED -> unknown
    }
}

fun ShipmentTrackingCarrierDetail.toEasyPostCarrierDetail(): EasyPostCarrierDetail {
    return EasyPostCarrierDetail(
        service = service,
        container_type = containerType,
        est_delivery_date_local = estimatedDeliveryDateLocal,
        est_delivery_time_local = estimatedDeliveryTimeLocal,
        origin_location = originLocation,
        origin_tracking_location = originTrackingLocation?.toEasyPostTrackingLocation(),
        destination_location = destinationLocation,
        destination_tracking_location = destinationTrackingLocation?.toEasyPostTrackingLocation(),
        guaranteed_delivery_date = guaranteedDeliveryDate,
        alternate_identifier = alternateIdentifier,
        initial_delivery_attempt = initialDeliveryAttempt,
    )
}

fun ShipmentTrackingLocation.toEasyPostTrackingLocation(): EasyPostTrackingLocation {
    return EasyPostTrackingLocation(
        city = city,
        state = state,
        country = countryCode,
        zip = postalCode,
    )
}

fun ShipmentTracker.hasValidTrackerStatus(): Boolean {
    return status != null && status in VALID_SHIPMENT_TRACKING_STATES
}

fun ShipmentTrackingDetail.getValidUpdatedAt(
    now: DateTime,
    shipmentToken: Token<SHIPMENT>,
): DateTime {
    val parsedDateTime = DateTime.parse(updatedAt)

    // If the parsed date is in the future, log a warning and default to now
    return if (parsedDateTime.isAfter(now)) {
        logger.warn("Future $status date: $parsedDateTime for [shipmentToken=$shipmentToken]. Defaulting to [now=$now].")

        now
    } else {
        parsedDateTime
    }
}
