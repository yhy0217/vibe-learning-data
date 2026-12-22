package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** PostNL:
 * 2 letters + 9 digits + NL
 */
private val POST_NL_TRACKING_CODE_REGEX = "^[A-Z]{2}\\d{9}NL\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.POSTNL`.
 */
object PostNlTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = POST_NL_TRACKING_CODE_REGEX
}
