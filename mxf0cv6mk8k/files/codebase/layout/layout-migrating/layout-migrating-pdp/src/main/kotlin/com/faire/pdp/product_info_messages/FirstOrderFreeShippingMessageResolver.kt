package com.faire.pdp.product_info_messages

import com.faire.proto.data.FreeShippingReason

/**
 * Decides whether the PDP first-order free shipping promo message is shown.
 *
 * Parity contract shared by the monolith PDP and the Layout service: the message is shown IFF the
 * viewer is an identified retailer, the request is not from a mobile app, and at least one validated
 * free shipping status carries [FreeShippingReason.FIRST_ORDER_FREE_SHIPPING]. Callers pass
 * `hasRetailer = retailer != null` so that the null-retailer gate stays part of this contract.
 */
object FirstOrderFreeShippingMessageResolver {
    fun shouldShowFirstOrderFreeShippingMessage(
        hasRetailer: Boolean,
        isMobileApp: Boolean,
        validatedFreeShippingReasons: List<FreeShippingReason?>,
    ): Boolean {
        if (!hasRetailer || isMobileApp) return false

        return validatedFreeShippingReasons.any { it == FreeShippingReason.FIRST_ORDER_FREE_SHIPPING }
    }
}
