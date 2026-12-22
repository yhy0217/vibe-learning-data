package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductInventoryStatus.IN_STOCK
import com.faire.catalogs.inventory.api.ProductInventoryStatus.LOW_STOCK
import com.faire.catalogs.inventory.api.ProductInventoryStatus.OUT_OF_STOCK

internal object InventoryAlertTransitionClassifier {

    private val WORSENING_TRANSITIONS = setOf(
        IN_STOCK to LOW_STOCK,
        IN_STOCK to OUT_OF_STOCK,
        LOW_STOCK to OUT_OF_STOCK,
    )

    fun isAlertable(
        fromStatus: ProductInventoryStatus,
        toStatus: ProductInventoryStatus,
        targetStatusNames: Collection<String>,
    ): Boolean = (fromStatus to toStatus) in WORSENING_TRANSITIONS && toStatus.name in targetStatusNames
}
