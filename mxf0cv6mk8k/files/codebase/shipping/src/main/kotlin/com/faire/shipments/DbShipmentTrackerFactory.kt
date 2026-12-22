package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentTrackerFactory @Inject internal constructor(
    private val clock: Clock,
) {

    fun create(
        session: WriteSession,
        trackingCode: String?,
        carrier: ShipmentTrackingCarrier,
        vendor: ShipmentTrackingVendor,
        vendorTrackerId: String?,
        vendorShipmentId: String?,
        status: TrackingStatus,
        shipment: DbShippingShipment,
        trackingUrl: String?,
        shipmentTracker: ShipmentTracker,
    ): DbShipmentTracker {
        val dbShipmentTracker = DbShipmentTracker()
        dbShipmentTracker.id = Id.generate()
        dbShipmentTracker.trackingCode = trackingCode
        dbShipmentTracker.carrier = carrier
        dbShipmentTracker.vendor = vendor
        dbShipmentTracker.vendorTrackerId = vendorTrackerId
        dbShipmentTracker.vendorShipmentId = vendorShipmentId
        dbShipmentTracker.status = status
        dbShipmentTracker.trackingUrl = trackingUrl
        dbShipmentTracker.setTrackedStatuses(shipmentTracker)
        dbShipmentTracker.shipment = shipment
        dbShipmentTracker.ensureToken()
        // Set lastTrackingUpdate on create (status is being set for the first time)
        dbShipmentTracker.lastTrackingUpdate = clock.currentDateTime()
        session.save(dbShipmentTracker)
        shipment.addShipmentTracker(dbShipmentTracker)

        return dbShipmentTracker
    }

    fun createOrUpdate(
        session: WriteSession,
        trackingCode: String?,
        carrier: ShipmentTrackingCarrier,
        vendor: ShipmentTrackingVendor,
        vendorTrackerId: String?,
        vendorShipmentId: String?,
        status: TrackingStatus,
        shipment: DbShippingShipment,
        trackingUrl: String?,
        shipmentTracker: ShipmentTracker,
        now: DateTime,
    ): DbShipmentTracker {
        val existingTrackers = ShipmentTrackerQueries.findShipmentTrackers(session, shipment, carrier, trackingCode, now)
            .sortedByDescending { it.updatedAt }

        // Soft-delete all except the most recent tracker for this tracking code and shipment
        // This is expected to occur rarely, in the case where 2 trackers were created simultaneously
        val mostRecentTracker = existingTrackers.firstOrNull()
        for (tracker in existingTrackers.drop(1)) {
            tracker.softDelete(session)
        }

        // Use the most recent tracker or create a new one if none exists
        val isNewTracker = mostRecentTracker == null
        val oldStatus = mostRecentTracker?.status
        val dbShipmentTracker = mostRecentTracker ?: DbShipmentTracker().apply { id = Id.generate() }
        dbShipmentTracker.trackingCode = trackingCode
        dbShipmentTracker.carrier = carrier
        dbShipmentTracker.vendor = vendor
        dbShipmentTracker.vendorTrackerId = vendorTrackerId
        dbShipmentTracker.vendorShipmentId = vendorShipmentId
        dbShipmentTracker.status = status
        dbShipmentTracker.trackingUrl = trackingUrl
        dbShipmentTracker.setTrackedStatuses(shipmentTracker)
        dbShipmentTracker.shipment = shipment
        dbShipmentTracker.ensureToken()

        // Update lastTrackingUpdate only when status changes (or on create)
        if (isNewTracker || oldStatus != status) {
            dbShipmentTracker.lastTrackingUpdate = clock.currentDateTime()
        }

        session.save(dbShipmentTracker)
        if (isNewTracker) {
            shipment.addShipmentTracker(dbShipmentTracker)
        }
        return dbShipmentTracker
    }
}
