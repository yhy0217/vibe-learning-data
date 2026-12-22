package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** UPS:
 * 9/10/12/18 digits
 * H/V + 10 digits
 * 1Z + 15 alphanumeric chars + 1 digit
 */
private val UPS_TRACKING_CODE_REGEX = (
    "^(\\d{9,10}|\\d{12}|\\d{18})\$" + // 9/10/12/18 digits
        "|^[HV]\\d{10}\$" + // H/V + 10 digits
        "|^1Z[A-Z0-9]{15}\\d\$" // 1Z + 15 alphanumeric chars + 1 digit
    ).toRegex(RegexOption.IGNORE_CASE)

object UpsTrackingCodeValidator : ShipmentTrackingCodeValidator {

    override val carrierSpecificRegex = UPS_TRACKING_CODE_REGEX
}
