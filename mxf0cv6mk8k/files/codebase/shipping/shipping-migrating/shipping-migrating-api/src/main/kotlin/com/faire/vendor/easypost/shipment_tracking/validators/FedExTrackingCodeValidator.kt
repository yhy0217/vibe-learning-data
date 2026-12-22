package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** FedEx:
 * 10/12/14/15/20/22 digits
 */
private val FEDEX_TRACKING_CODE_REGEX = "^(\\d{10}|\\d{12}|\\d{14,15}|\\d{20}|\\d{22})\$"
    .toRegex(RegexOption.IGNORE_CASE)

object FedExTrackingCodeValidator : ShipmentTrackingCodeValidator {

    override val carrierSpecificRegex = FEDEX_TRACKING_CODE_REGEX
}
