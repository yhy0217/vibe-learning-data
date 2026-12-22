package com.faire.vendor.easypost.shipment_tracking.validators

import com.faire.shipments.shipment_tracking.validators.ShipmentTrackingCodeValidator
import kotlin.text.RegexOption.IGNORE_CASE

/** DHL eCommerce:
 * 2 letters + 8-37 alphanumeric chars
 * 5 letters + 5-34 alphanumeric chars
 * Note: DHL eCommerce tracking codes are not the same as DHL Express ones.
 * See: https://www.mydhli.com/ca-en/home/tracking/id-labels.html
 */
private val DHL_ECOMMERCE_TRACKING_CODE_REGEX = "^[A-Z]{2}[A-Z0-9]{8,37}\$|^\\d{5}[A-Z0-9]{5,34}\$".toRegex(IGNORE_CASE)

/**
 * The tracking code validator for `ShipmentTrackingCarrier.DHL_ECOMMERCE`.
 */
object DhlEcommerceTrackingCodeValidator : ShipmentTrackingCodeValidator {
    override val carrierSpecificRegex = DHL_ECOMMERCE_TRACKING_CODE_REGEX
}
