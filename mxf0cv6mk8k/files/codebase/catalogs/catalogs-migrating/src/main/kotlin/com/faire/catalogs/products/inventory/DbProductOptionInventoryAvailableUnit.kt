package com.faire.catalogs.products.inventory

import com.faire.persistence.DbEntity
import com.faire.products.inventory.OptionInventoryKey

interface DbProductOptionInventoryAvailableUnit : DbEntity {
    val inventoryKey: OptionInventoryKey

    /**
     * Replicates the components making up this inventory unit's value.
     */
    fun replicateInventoryComponents()
}
