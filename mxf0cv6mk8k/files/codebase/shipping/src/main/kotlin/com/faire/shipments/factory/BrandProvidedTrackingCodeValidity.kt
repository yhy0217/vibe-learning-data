package com.faire.shipments.factory

import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.vendor.easypost.shipment_tracking.validators.ShipmentTrackingCodeValidators

internal object BrandProvidedTrackingCodeValidity {
    /**
     * Call only when the carrier or tracking code changed, so later unrelated writes keep the stored result.
     * Pass [useEasyPostTracker] = false when the brand changed the carrier in this write: the stored tracker
     * still reflects the previous carrier until the tracker is refreshed.
     */
    fun refresh(session: WriteSession, dbShipment: DbShippingShipment, useEasyPostTracker: Boolean = true) {
        if (dbShipment.labelPurchasedBy != Shipment.LabelPurchasedBy.BRAND) return
        val carrier = dbShipment.resolveBrandProvidedTrackingCarrier(useEasyPostTracker)
        val validator = carrier?.let { ShipmentTrackingCodeValidators.byCarrier[it] }
        dbShipment.isBrandProvidedTrackingCodeValid = validator?.isValidTrackingCode(dbShipment.trackingCode)
    }
}
