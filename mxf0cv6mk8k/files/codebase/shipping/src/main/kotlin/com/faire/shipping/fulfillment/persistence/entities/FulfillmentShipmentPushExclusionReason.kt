package com.faire.shipping.fulfillment.persistence.entities

enum class FulfillmentShipmentPushExclusionReason(val alerts: Boolean) {
    BRAND_ORDER_REFUSED(alerts = false),
    ADDED_AFTER_ORDER_SHIPPED(alerts = true),
    TRACKING_CODE_IN_USE(alerts = true),
    SHIPMENT_UPDATE_REJECTED(alerts = true),
    MISSING_FROM_VENDOR_ORDER(alerts = true),
    TRACKING_SYNC_DISABLED(alerts = false),
    CANCELLED_BY_VENDOR(alerts = false),
    EXCEPTION_AT_VENDOR(alerts = false),
    NO_LINKABLE_PRODUCTS(alerts = false),
    RETRY_WINDOW_EXPIRED(alerts = true),
    MISSING_VENDOR_ORDER_ID(alerts = true),
    FULFILLED_OUTSIDE_FBF(alerts = true),
}
