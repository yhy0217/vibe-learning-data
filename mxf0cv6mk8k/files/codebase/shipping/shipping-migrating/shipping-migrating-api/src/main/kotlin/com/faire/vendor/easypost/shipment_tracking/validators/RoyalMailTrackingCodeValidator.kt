package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** Royal Mail:
 * 2 letters + 9 digits + GB
 */
private val ROYAL_MAIL_TRACKING_CODE_REGEX = "[A-Z]{2}\\d{9}GB\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.ROYAL_MAIL`.
 */
object RoyalMailTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = ROYAL_MAIL_TRACKING_CODE_REGEX
}
