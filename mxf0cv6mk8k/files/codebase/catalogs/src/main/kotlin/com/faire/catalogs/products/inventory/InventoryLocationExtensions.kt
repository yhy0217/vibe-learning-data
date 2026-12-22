package com.faire.catalogs.products.inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.proto.data.InventoryLocation

fun InventoryLocationManagedBy.toProto(): InventoryLocation.ManagedBy {
    return when (this) {
        InventoryLocationManagedBy.BRAND -> InventoryLocation.ManagedBy.BRAND
        InventoryLocationManagedBy.FAIRE -> InventoryLocation.ManagedBy.FAIRE
    }
}

fun InventoryLocation.ManagedBy.toData(): InventoryLocationManagedBy {
    return when (this) {
        InventoryLocation.ManagedBy.BRAND -> InventoryLocationManagedBy.BRAND
        InventoryLocation.ManagedBy.FAIRE -> InventoryLocationManagedBy.FAIRE
        InventoryLocation.ManagedBy.MANAGED_BY_UNKNOWN ->
            throw IllegalArgumentException("managedBy must not be $this")
    }
}

fun List<InventoryLocation>.sortedForDisplay(): List<InventoryLocation> {
    return sortedWith(compareBy({ it.displayName }, { it.inventoryLocationToken }))
}
