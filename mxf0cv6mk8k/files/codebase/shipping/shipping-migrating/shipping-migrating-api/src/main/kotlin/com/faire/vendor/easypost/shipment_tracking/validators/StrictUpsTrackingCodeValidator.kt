package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator

/** UPS:
 * 1Z + 15 alphanumeric chars + 1 digit
 */
object StrictUpsTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = "^1Z[A-Z0-9]{15}\\d\$".toRegex(RegexOption.IGNORE_CASE)
}
