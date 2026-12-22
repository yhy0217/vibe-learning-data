package com.faire.shipping.shipments.actions

import com.faire.proto.data.Shipment
import com.faire.shipping.persistence.entities.DbShippingShipment

/**
 * Best-effort wire `Shipment` projection from a `DbShippingShipment`. Mirrors the columns
 * the monolith's `ShipmentWireable.toWire` populates from the `shipments` row itself; omits
 * fields that require traversing relations the shipping service doesn't own (shipment items,
 * brand orders, easyPost shipment, trackers, insurance, physical measurements).
 *
 * This extension exists only to support legacy API responses (the monolith's
 * `setSendReminders` endpoint returns a wire `Shipment`, and the shipping-service equivalent
 * must stay shape-compatible during the migration window). New shipping-service code should
 * not depend on this — produce wire `Shipment` protos through the appropriate domain path
 * instead.
 */
@Deprecated(
    message = "Only used to keep legacy API responses wire-compatible during the shipping " +
        "service extraction. Do not introduce new call sites.",
)
internal fun DbShippingShipment.toPartialWireShipment(): Shipment {
    return Shipment(
        token = token.id,
        provider = provider?.toClientString(),
        service = service,
        trackingCode = trackingCode,
        trackingCodeUpdatedAt = trackingCodeUpdatedAt?.millis,
        trackingStatus = trackingStatus,
        trackerCreationFailedAt = trackerCreationFailedAt?.millis,
        shippingLabelUrl = shippingLabelUrl,
        deliveryConfirmation = deliveryConfirmation,
        incoterm = incoterm,
        shippedAt = createdAt.millis,
        inTransitAt = inTransitAt?.millis,
        deliveryEtaAt = deliveryEtaAt?.millis,
        deliveredAt = deliveredAt?.millis,
        returnedAt = returnedAt?.millis,
        failedAt = failedAt?.millis,
        createdAt = createdAt.millis,
        updatedAt = updatedAt.millis,
        easyPostShipmentId = easyPostShipmentId,
        valueOfGoods = valueOfGoods,
        shippingLabelPrintingPreference = shippingLabelPrintingPreference,
        handDelivered = handDelivered,
        pickupRequested = pickupRequested,
        isShipWithFaire = isShipWithFaire,
        cancelledAt = cancelledAt?.millis,
        brandProvidedShippingProviderName = brandProvidedShippingProviderName,
        sendReminders = sendReminders,
        vendorReference = vendorReference,
        fulfillmentMethod = fulfillmentMethod,
        palletCount = palletCount,
        shipmentType = shipmentType,
        state = state,
    )
}
