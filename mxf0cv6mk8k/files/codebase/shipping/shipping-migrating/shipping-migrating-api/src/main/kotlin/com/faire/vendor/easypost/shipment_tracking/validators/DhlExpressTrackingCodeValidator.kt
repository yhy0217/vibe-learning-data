package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** DHL Express:
 * 10 digits
 * (JD00 or JJD00) + 8-20 digits
 * (JD01 or JJD01) + 8-20 digits
 * JVGL + 8-20 digits
 * Note: DHL Express tracking codes are not the same as DHL eCommerce ones.
 * See: https://www.mydhli.com/global-en/home/tracking/id-labels.html
 * We've simplified the regex below a bit to keep it more manageable.
 */
private val DHL_EXPRESS_TRACKING_CODE_REGEX = "^(000|J{1,2}D0[01]|JVGL)?\\d{8,20}\$".toRegex(RegexOption.IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.DHL_EXPRESS`.
 */
object DhlExpressTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = DHL_EXPRESS_TRACKING_CODE_REGEX
}
