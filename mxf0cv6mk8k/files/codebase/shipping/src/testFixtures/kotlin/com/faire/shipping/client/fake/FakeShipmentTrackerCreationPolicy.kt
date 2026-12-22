package com.faire.shipping.client.fake

import com.faire.settings.Settings
import com.faire.shipments.ShipmentTrackerDetectionSkipPolicy

object FakeShipmentTrackerCreationPolicy {
    fun shouldCreateShipmentTracker(
        settings: Settings,
        trackingCode: String?,
        handDelivered: Boolean?,
        brandProvidedCarrier: String?,
        providerName: String?,
    ): Boolean {
        if (trackingCode.isNullOrEmpty() || handDelivered == true) return false

        return !ShipmentTrackerDetectionSkipPolicy.shouldSkipTrackerDetection(
            settings = settings,
            brandProvidedCarrier = brandProvidedCarrier,
            provider = providerName,
        )
    }
}
