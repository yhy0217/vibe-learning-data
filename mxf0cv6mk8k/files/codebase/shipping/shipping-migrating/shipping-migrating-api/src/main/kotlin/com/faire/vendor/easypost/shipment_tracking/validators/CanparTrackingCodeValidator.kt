package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** Canpar:
 * 1 letter + 12/20/21 digits
 */
private val CANPAR_TRACKING_CODE_REGEX = "^[A-Z](\\d{12}|\\d{20}|\\d{21})\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.CANPAR`.
 */
object CanparTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = CANPAR_TRACKING_CODE_REGEX
}
