package com.faire.shipments.event_consumers

import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentTrackerEvent
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class ShipmentTrackerEventConsumer @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : BatchEventConsumer<ShipmentTrackerEvent> {
    override fun consumeBatch(events: List<ShipmentTrackerEvent>) {
        shipmentOwnerRouter.forEachShipmentOwnerBucket(events, { it.token }) { bucket ->
            transactor.callPrimary { session ->
                val shipmentsByToken = ShippingShipmentQueries.findByTokens(session, bucket.map { it.token })
                    .associateBy { it.token }
                for (event in bucket) {
                    val dbShipment = shipmentsByToken[event.token] ?: continue
                    if (dbShipment.trackingStatus == null || dbShipment.trackingStatus!! < event.trackingStatus) {
                        dbShipment.trackingStatus = event.trackingStatus
                        session.update(dbShipment)
                    }
                }
            }
        }
    }
}
