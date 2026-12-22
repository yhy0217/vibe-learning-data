package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.RESTOCK_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.xlsx.columns.ColumnIdentifier

internal object DateOptionalCells {
    private val IDENTIFIERS: Set<ColumnIdentifier> = setOf(
        RESTOCK_DATE,
        ORDER_BY_DATE,
        SHIP_BY_END_DATE,
    )

    fun isDroppable(identifier: ColumnIdentifier): Boolean = identifier in IDENTIFIERS
}
