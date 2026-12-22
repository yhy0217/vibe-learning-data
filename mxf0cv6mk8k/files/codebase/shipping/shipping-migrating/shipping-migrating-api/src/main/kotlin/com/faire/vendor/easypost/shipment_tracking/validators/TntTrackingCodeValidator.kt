package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** TNT:
 * (6 or 9) digits
 * (GD or GE) + 9 digits + (WW, US, or CN)
 */
private val TNT_TRACKING_CODE_REGEX = "^(\\d{6}|\\d{9})\$|^G[DE]\\d{9}(WW|US|CN)\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.TNT`.
 */
object TntTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = TNT_TRACKING_CODE_REGEX
}
