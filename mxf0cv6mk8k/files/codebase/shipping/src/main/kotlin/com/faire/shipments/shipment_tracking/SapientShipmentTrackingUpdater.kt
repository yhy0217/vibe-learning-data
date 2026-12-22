package com.faire.shipments.shipment_tracking

import com.faire.persistence.WriteSession
import com.faire.proto.sapient.SapientWebhookEvent
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment

/**
 * Interface to update the shipment tracking information received from the Sapient webhook event.
 */
internal interface SapientShipmentTrackingUpdater {
    fun update(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        dbShipmentTracker: DbShipmentTracker?,
        sapientWebhookEvent: SapientWebhookEvent,
    )
}
