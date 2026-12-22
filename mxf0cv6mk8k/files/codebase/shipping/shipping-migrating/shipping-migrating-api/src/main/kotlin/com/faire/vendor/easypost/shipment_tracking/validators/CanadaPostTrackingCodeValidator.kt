package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator
import kotlin.text.RegexOption.IGNORE_CASE

/** Canada Post:
 * 11-13 digits
 * 16 digits
 * 2 letters + 9 digits + 2 letters
 */
private val CANADA_POST_TRACKING_CODE_REGEX = "^(\\d{11,13}|\\d{16})\$|^[A-Z]{2}\\d{9}[A-Z]{2}\$".toRegex(IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.CANADA_POST`.
 */
object CanadaPostTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = CANADA_POST_TRACKING_CODE_REGEX
}
