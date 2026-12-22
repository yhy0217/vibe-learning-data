package com.faire.catalogs.inventory.endpoint

import com.faire.api.requireRequest

internal object InventoryQuantityUpdateValidator {
    fun requireNotBothAvailableAndOnHandSet(
        availableQuantities: Map<*, *>,
        onHandQuantities: Map<*, *>,
    ) {
        requireRequest(availableQuantities.isEmpty() || onHandQuantities.isEmpty()) {
            "Cannot set both on hand and available quantities"
        }
    }
}
