package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** ParcelForce:
 * 12 digits
 * 11/16/21 alphanumeric chars
 * 2 letters + 7 digits
 * 4 letters + 10 digits
 * 2 letters + 9 digits + 2 letters
 */
private val PARCELFORCE_TRACKING_CODE_REGEX = (
    "^\\d{12}\$" + // 12 digits
        "|^([A-Z0-9]{11}|[A-Z0-9]{16}|[A-Z0-9]{21})\$" + // 11/16/21 alphanumeric chars
        "|^[A-Z]{2}\\d{7}\$" + // 2 letters + 7 digits
        "|^[A-Z]{4}\\d{10}\$" + // 4 letters + 10 digits
        "|^[A-Z]{2}\\d{9}[A-Z]{2}\$" // 2 letters + 9 digits + 2 letters
    ).toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.PARCELFORCE`.
 */
object ParcelforceTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = PARCELFORCE_TRACKING_CODE_REGEX
}
