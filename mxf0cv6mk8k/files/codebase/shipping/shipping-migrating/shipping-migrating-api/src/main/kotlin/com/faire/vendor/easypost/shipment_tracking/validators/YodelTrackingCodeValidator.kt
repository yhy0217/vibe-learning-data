package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** Yodel:
 * 8 digits
 * (JD or JJD) + 16 digits
 */
private val YODEL_TRACKING_CODE_REGEX = "^\\d{8}\$|^J{1,2}D\\d{16}\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.YODEL`.
 */
object YodelTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = YODEL_TRACKING_CODE_REGEX
}
