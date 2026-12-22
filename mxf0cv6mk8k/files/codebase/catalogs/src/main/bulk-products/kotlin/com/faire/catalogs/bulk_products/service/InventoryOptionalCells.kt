package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.xlsx.columns.ColumnIdentifier

internal object InventoryOptionalCells {
    private val IDENTIFIERS: Set<ColumnIdentifier> = setOf(ON_HAND_INVENTORY)

    fun isDroppable(identifier: ColumnIdentifier): Boolean = identifier in IDENTIFIERS
}
