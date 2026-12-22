package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** Colissimo:
 * 11-15 alphanumeric chars
 */
private val COLISSIMO_TRACKING_CODE_REGEX = "^[A-Z0-9]{11,15}\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.COLISSIMO`.
 */
object ColissimoTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = COLISSIMO_TRACKING_CODE_REGEX
}
