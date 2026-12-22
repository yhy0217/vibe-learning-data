package com.faire.shipments.shipment_tracking

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingShipment
import org.joda.time.DateTime

/**
 * Interface to update the shipment tracking information received from the tracker.
 */
internal interface EasyPostShipmentTrackingUpdater {
    fun update(
        session: WriteSession,
        dbShipment: DbShippingShipment?,
        dbShipmentTracker: DbShipmentTracker?,
        easyPostTracker: EasyPostTracker,
    ): Boolean

    data class ShipmentTrackingUpdate(
        val shipmentToken: Token<TokenType.SHIPMENT>,
        var provider: ShipmentCarrier? = null,
        var trackingStatus: Shipment.TrackingStatus? = null,
        var failedAt: DateTime? = null,
        var returnedAt: DateTime? = null,
        var deliveryEtaAt: DateTime? = null,
        var easyPostTracker: EasyPostTracker? = null,
    )
}
