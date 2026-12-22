package com.faire.shipments.shipment_tracking.vendor.extensions

import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.sapient.SapientCreateTrackerResponse
import com.faire.proto.sapient.SapientWebhookEvent
import com.faire.proto.sapient.SapientWebhookEvent.Event
import com.faire.proto.sapient.SapientWebhookEvent.Location
import com.faire.proto.sapient.SapientWebhookEvent.Milestone
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier.ROYAL_MAIL
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor.SAPIENT

internal fun SapientCreateTrackerResponse.toShipmentTracker(): ShipmentTracker {
    // Sapient tracker response does not contain a tracker id or status
    return ShipmentTracker(
        trackingCode = trackingNumber,
        vendorShipmentId = shipmentId,
        carrier = ROYAL_MAIL,
        vendor = SAPIENT,
        status = TrackingStatus.UNKNOWN,
    )
}

internal fun SapientWebhookEvent.toShipmentTracker(): ShipmentTracker {
    val trackingStatus = milestone?.toTrackingStatus() ?: TrackingStatus.UNKNOWN

    return ShipmentTracker(
        trackingCode = trackingNumber,
        vendorShipmentId = shipmentId,
        carrier = ROYAL_MAIL,
        vendor = SAPIENT,
        trackingDetails = events.toTrackingDetails(trackingStatus),
        status = trackingStatus,
    )
}

private fun List<Event>.toTrackingDetails(trackingStatus: TrackingStatus): List<ShipmentTracker.ShipmentTrackingDetail> {
    return this.map { webhookEvent ->
        ShipmentTracker.ShipmentTrackingDetail(
            message = webhookEvent.eventDescription,
            status = trackingStatus,
            updatedAt = webhookEvent.eventDateTime?.toFormattedDateTime(webhookEvent.eventUtcOffset),
            location = webhookEvent.eventLocation?.toShipmentTrackingLocation(),
        )
    }
}

private fun Milestone.toTrackingStatus(): TrackingStatus {
    return when (this) {
        Milestone.MILESTONE_UNKNOWN -> TrackingStatus.UNKNOWN
        Milestone.ITS_ON_ITS_WAY -> TrackingStatus.PRE_TRANSIT
        Milestone.IN_TRANSIT -> TrackingStatus.IN_TRANSIT
        Milestone.TRANSIT_DELAY -> TrackingStatus.IN_TRANSIT
        Milestone.IN_CUSTOMS -> TrackingStatus.IN_TRANSIT
        Milestone.OUT_FOR_DELIVERY -> TrackingStatus.OUT_FOR_DELIVERY
        Milestone.DELIVERY_ATTEMPT_FAILED -> TrackingStatus.FAILURE
        Milestone.READY_FOR_COLLECTION -> TrackingStatus.AVAILABLE_FOR_PICKUP
        Milestone.DELIVERED -> TrackingStatus.DELIVERED
        Milestone.COLLECTED -> TrackingStatus.DELIVERED
        Milestone.PART_DELIVERED -> TrackingStatus.DELIVERED
        Milestone.UNDELIVERABLE -> TrackingStatus.FAILURE
    }
}

private fun String.toFormattedDateTime(offset: String?): String {
    // Sapient event date time is in the format "YYYY-MM-DD HH:MM:SS"
    val formattedEventDateTime = this.trim().replace(" ", "T")
    // Sapient event offset is in the format "[+/-]HH:MM"
    val formattedEventOffset = offset?.trim() ?: ""

    return formattedEventDateTime + formattedEventOffset
}

private fun Location.toShipmentTrackingLocation(): ShipmentTracker.ShipmentTrackingLocation {
    return ShipmentTracker.ShipmentTrackingLocation(
        city = location,
        countryCode = countryCode,
    )
}
