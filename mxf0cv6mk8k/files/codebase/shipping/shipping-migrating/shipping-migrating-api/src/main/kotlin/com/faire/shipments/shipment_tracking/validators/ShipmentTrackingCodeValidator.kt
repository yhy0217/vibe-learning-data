package com.faire.shipments.shipment_tracking.validators

import com.faire.common.removeAllWhitespaces

interface ShipmentTrackingCodeValidator {
    val carrierSpecificRegex: Regex?
        get() = null

    fun isValidTrackingCode(trackingCode: String?): Boolean {
        trackingCode ?: return false

        val trimmedTrackingCode = trackingCode.removeAllWhitespaces()

        return carrierSpecificRegex?.matches(trimmedTrackingCode) ?: false
    }
}
