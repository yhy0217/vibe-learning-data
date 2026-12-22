package com.faire.shipping.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.proto.data.Shipment
import com.faire.shipments.ShipmentCarrier
import com.faire.yawn.project.YawnProjection
import org.joda.time.DateTime

@YawnProjection
internal data class ShipmentTrackingCodeMatchRow(
    val normalizedTrackingCode: String?,
    val shipmentToken: Token<SHIPMENT>,
    val provider: ShipmentCarrier?,
    val fulfillmentMethod: Shipment.FulfillmentMethod,
    val createdAt: DateTime,
)
