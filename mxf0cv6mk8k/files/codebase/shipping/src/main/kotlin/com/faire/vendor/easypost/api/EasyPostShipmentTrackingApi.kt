package com.faire.vendor.easypost.api

import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier

/**
 * Interface for EasyPost shipment tracking API that gets and creates shipment trackers.
 */
internal interface EasyPostShipmentTrackingApi {
    /**
     * Get a tracker by tracking code.
     */
    fun getTracker(trackingCode: String): ShipmentTracker?

    /**
     * Get a tracker by vendor tracker ID.
     */
    fun getTrackerById(carrier: ShipmentTrackingCarrier?, vendorTrackerId: String): ShipmentTracker?

    /**
     * Create a new tracker.
     */
    fun createTracker(
        trackingCode: String,
        carrier: ShipmentCarrier?,
    ): ShipmentTracker?

    /**
     * Attempts to create a tracker for validation purposes. Unlike [createTracker], this method
     * returns a structured [TrackerCreationResult] containing either the tracker or a parsed
     * error code, and does not persist a shipment tracker.
     *
     * When [carrier] is non-null its canonical EasyPost name is used; otherwise
     * [brandProvidedCarrier] is passed through verbatim so EasyPost can attempt carrier detection
     * from the brand's raw string.
     */
    fun createTrackerForValidation(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        brandProvidedCarrier: String?,
    ): TrackerCreationResult
}
