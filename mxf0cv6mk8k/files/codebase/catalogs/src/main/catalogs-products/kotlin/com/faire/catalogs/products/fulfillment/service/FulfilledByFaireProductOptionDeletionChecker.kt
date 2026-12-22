package com.faire.catalogs.products.fulfillment.service

import com.faire.products.inventory.InventoryQuantity

internal object FulfilledByFaireProductOptionDeletionChecker {
    fun hasStock(onHandUnits: InventoryQuantity): Boolean =
        onHandUnits is InventoryQuantity.Quantity && onHandUnits > InventoryQuantity.Quantity.Zero
}
