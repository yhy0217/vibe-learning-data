package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator
import kotlin.text.RegexOption.IGNORE_CASE

/** Purolator:
 * 10/12 digits
 * 3 letters + 9 digits
 */
private val PUROLATOR_TRACKING_CODE_REGEX = "^(\\d{10}|\\d{12})\$|^[A-Z]{3}\\d{9}\$".toRegex(IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.PUROLATOR`.
 */
object PurolatorTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = PUROLATOR_TRACKING_CODE_REGEX
}
