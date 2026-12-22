package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** GLS/GSO:
 * 10-12/14/20 digits
 * 2 digits + B + 5 alphanumeric chars
 * 2 digits + AE + 4 alphanumeric chars
 */
private val GLS_TRACKING_CODE_REGEX =
    "^(\\d{10,12}|\\d{14}|\\d{20})\$|^\\d{2}(B[A-Z0-9]{5}|AE[A-Z0-9]{4})\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.GLS`.
 */
object GlsTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = GLS_TRACKING_CODE_REGEX
}
