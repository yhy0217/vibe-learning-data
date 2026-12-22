package com.faire.shipping.client

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toDateTime
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.MostValidShipmentTrackerSelector
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.ShipmentTrackerEvent
import com.faire.shipments.ShipmentTrackerReplicationEvent

private val TRACKER_WITHOUT_TRACKING_UPDATE_RANK = 0L.toDateTime()

internal fun ServiceEventFixture.withMostValidShipmentTracker(shipmentEvent: ShipmentEvent): ShipmentEvent =
    shipmentEvent.copy(shipmentTracker = findMostValidShipmentTrackerReplicationEvent(shipmentEvent))

internal fun ServiceEventFixture.refreshMostValidShipmentTracker(shipmentToken: Token<SHIPMENT>) {
    val shipmentEvent = singleShipmentOrNull(shipmentToken) ?: return
    if (findMostValidShipmentTrackerReplicationEvent(shipmentEvent) != shipmentEvent.shipmentTracker) {
        updateShipment(shipmentToken) { it }
    }
}

private fun ServiceEventFixture.findMostValidShipmentTrackerReplicationEvent(
    shipmentEvent: ShipmentEvent,
): ShipmentTrackerReplicationEvent? {
    val candidates = getShipmentTrackerEvents()
        .asSequence()
        .filter { it.token == shipmentEvent.token }
        .sortedBy { it.shipmentTrackerToken?.id }
        .toList()
    return MostValidShipmentTrackerSelector.select(
        candidates = candidates,
        shipmentTrackingCode = shipmentEvent.trackingCode,
        shipmentProvider = shipmentEvent.provider,
        trackingCode = { it.trackingCode },
        status = { it.trackingStatus },
        createdAt = { it.lastTrackingUpdate ?: TRACKER_WITHOUT_TRACKING_UPDATE_RANK },
    )?.toShipmentTrackerReplicationEvent()
}

private fun ShipmentTrackerEvent.toShipmentTrackerReplicationEvent(): ShipmentTrackerReplicationEvent =
    ShipmentTrackerReplicationEvent(
        shipmentToken = token,
        version = version,
        carrier = carrier ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
        vendor = vendor ?: ShipmentTrackingVendor.SHIPMENT_TRACKING_VENDOR_UNKNOWN,
        trackingCode = trackingCode,
        vendorTrackerId = vendorTrackerId,
        vendorShipmentId = vendorShipmentId,
        trackingUrl = trackingUrl,
        trackedStatuses = trackedStatuses,
        status = trackingStatus,
        lastTrackingUpdate = lastTrackingUpdate,
    )
