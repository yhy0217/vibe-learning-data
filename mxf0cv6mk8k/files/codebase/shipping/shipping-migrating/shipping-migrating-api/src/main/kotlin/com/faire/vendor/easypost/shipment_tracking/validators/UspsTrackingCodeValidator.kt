package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator
import kotlin.text.RegexOption.IGNORE_CASE

/** USPS:
 * 10/20/21/22/26/30/34 digits
 * 2 letters + 9 digits + 2 letters
 *
 * Codes of length 26, 30, and 34 are USPS Intelligent Mail barcodes.
 * Documentation for these codes can be found in Appendix 8.0 D here:'
 * https://postalpro.usps.com/shipping/impb/BarcodePackageIMSpec
 */
private val USPS_TRACKING_CODE_REGEX =
    "^(\\d{10}|\\d{20,22}|\\d{26}|\\d{30}|\\d{34})\$|^[A-Z]{2}\\d{9}[A-Z]{2}\$".toRegex(IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.USPS`.
 */
object UspsTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = USPS_TRACKING_CODE_REGEX
}
