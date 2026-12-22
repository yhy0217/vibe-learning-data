package com.faire.shipping.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.proto.data.Shipment
import com.faire.shipments.ShipmentCarrier
import org.joda.time.DateTime

/**
 * A shipment a tracking code matched, carrying the provider and fulfillment method so callers can scope the match to
 * the carrier and fulfillment flow they expect, and the creation time so they can choose between several matches.
 * [provider] is nullable because [DbShippingShipment.provider] is.
 */
data class ShipmentTrackingCodeMatch(
    val shipmentToken: Token<SHIPMENT>,
    val provider: ShipmentCarrier?,
    val fulfillmentMethod: Shipment.FulfillmentMethod,
    val createdAt: DateTime,
)
