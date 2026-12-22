package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** Australia Post:
 * 2 letters + 9 digits + AU (international)
 * 10-12 alphanumeric characters + 11 digits (domestic article ID, e.g. eParcel or MyPost Business)
 * 3-5 alphanumeric characters + 7 digits (domestic consignment ID)
 * R + 15 digits, optionally followed by 9 more digits (domestic R-prefixed ID)
 */
private val AUSTRALIA_POST_TRACKING_CODE_REGEX =
    "^[A-Z]{2}\\d{9}AU\$|^[A-Z0-9]{10,12}\\d{11}\$|^[A-Z0-9]{3,5}\\d{7}\$|^R\\d{15}(\\d{9})?\$"
        .toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.AUSTRALIA_POST`.
 */
object AustraliaPostTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = AUSTRALIA_POST_TRACKING_CODE_REGEX
}
