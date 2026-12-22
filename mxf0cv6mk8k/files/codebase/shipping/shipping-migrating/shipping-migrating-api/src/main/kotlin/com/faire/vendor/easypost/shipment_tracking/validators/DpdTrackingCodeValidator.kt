package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** DPD:
 * 10/12 digits
 * 14 digits + an optional alphanumeric char
 */
private val DPD_TRACKING_CODE_REGEX = "^(\\d{10}|\\d{12})\$|^\\d{14}[A-Z0-9]?\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.DPD`.
 */
object DpdTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = DPD_TRACKING_CODE_REGEX
}
