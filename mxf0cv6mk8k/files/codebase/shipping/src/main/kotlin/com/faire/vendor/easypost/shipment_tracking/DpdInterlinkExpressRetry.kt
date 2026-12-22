package com.faire.vendor.easypost.shipment_tracking

import com.faire.shipments.ShipmentCarrier

private val DPD_CARRIERS = setOf(ShipmentCarrier.DPD, ShipmentCarrier.DPDUK)

/**
 * Identifies EasyPost trackers created by the Interlink Express retry for DPD shipments.
 *
 * When a DPD or DPDUK tracker comes back unknown, Faire retries tracker creation as Interlink Express.
 * That tracker reports Interlink Express as its carrier, but the parcel is still the brand's DPD shipment,
 * so its webhooks must not replace the shipment provider.
 */
internal object DpdInterlinkExpressRetry {
    fun isRetryTrackerForDpdShipment(
        shipmentProvider: ShipmentCarrier?,
        trackerCarrier: ShipmentCarrier?,
    ): Boolean {
        return shipmentProvider in DPD_CARRIERS && trackerCarrier == ShipmentCarrier.INTERLINK_EXPRESS
    }
}
