package com.faire.shipping.fulfillment.service

internal enum class FulfillmentInventorySyncOperation(val id: String) {
    INVENTORY_SYNC("fbf-inventory-sync"),
    BUNDLE_INVENTORY_SYNC("fbf-bundle-inventory-sync"),
    PREPACK_INVENTORY_SYNC("fbf-prepack-inventory-sync"),
}
