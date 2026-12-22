package com.faire.catalogs.products.inventory.fake

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.inventory.getCommittedInventory
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.core.event.ServiceEventFixture
import com.faire.products.inventory.InventoryQuantity

internal object InternalInventoryHelper {
    fun resetAvailableInventory(
        serviceEventFixture: ServiceEventFixture,
        productOption: ProductOptionEvent,
        availableQuantity: InventoryQuantity,
    ) {
        val committedQuantity = serviceEventFixture.getCommittedInventory(
            optionToken = productOption.token,
        )?.committedQuantity ?: InventoryQuantity.Quantity.Zero

        // when resetting available inventory, we have to account for the available = on hand - committed formula
        // so we take the desired available quantity and add the committed quantity to it and then use that to set
        // the new on hand quantity.
        // This behaviour can be found in [CatalogsOnHandProductInventoryService.resetAvailableUnits]
        val newOnHandQuantity = when (availableQuantity) {
            is InventoryQuantity.Untracked -> InventoryQuantity.Untracked
            is InventoryQuantity.Quantity -> committedQuantity + availableQuantity
        }

        serviceEventFixture.resetOnHandInventory(
            brandToken = productOption.brandToken,
            productToken = productOption.productToken,
            productOptionToken = productOption.token,
            onHandQuantity = newOnHandQuantity,
        )
    }
}
