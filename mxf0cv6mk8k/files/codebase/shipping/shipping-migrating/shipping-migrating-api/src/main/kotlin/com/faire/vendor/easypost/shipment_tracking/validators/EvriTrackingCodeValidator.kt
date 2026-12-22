package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator
import kotlin.text.RegexOption.IGNORE_CASE

/** Evri:
 * 16 digits
 * 1 letter + 2 digits + 13 alphanumeric chars
 * 8 alphanumeric chars
 */
private val EVRI_TRACKING_CODE_REGEX = "^\\d{16}\$|^[A-Z]\\d{2}[A-Z0-9]{13}\$|^[A-Z0-9]{8}\$".toRegex(IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.EVRI`.
 */
object EvriTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = EVRI_TRACKING_CODE_REGEX
}
