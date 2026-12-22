package com.faire.shipments.shipment_tracking

import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment.TrackingStatus
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingVendor
import com.faire.shipments.DbShipmentTrackerFactory
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealShipmentTrackerWriter @Inject constructor(
    private val shipmentTrackerFactory: DbShipmentTrackerFactory,
    private val clock: Clock,
    @CrdbDefaultCustom private val transactor: Transactor,
) : ShipmentTrackerWriter {
    override fun saveTracker(
        shipmentTracker: ShipmentTracker?,
        trackingCode: String,
        shipmentToken: String?,
    ) {
        shipmentTracker ?: return
        if (shipmentToken != null) {
            transactor.callPrimary { session ->
                val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
                shipmentTrackerFactory.createOrUpdate(
                    session = session,
                    trackingCode = trackingCode,
                    carrier = shipmentTracker.carrier ?: ShipmentTrackingCarrier.SHIPMENT_TRACKING_CARRIER_UNKNOWN,
                    vendor = shipmentTracker.vendor ?: ShipmentTrackingVendor.SHIPMENT_TRACKING_VENDOR_UNKNOWN,
                    vendorTrackerId = shipmentTracker.vendorTrackerId,
                    vendorShipmentId = shipmentTracker.vendorShipmentId,
                    status = shipmentTracker.status ?: TrackingStatus.UNKNOWN,
                    shipment = dbShipment,
                    trackingUrl = shipmentTracker.trackingUrl,
                    shipmentTracker = shipmentTracker,
                    now = clock.currentDateTime(),
                )
            }
        }
    }
}
