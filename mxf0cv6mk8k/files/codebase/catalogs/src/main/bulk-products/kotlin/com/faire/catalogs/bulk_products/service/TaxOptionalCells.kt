package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.REDUCED_TAX_RATE
import com.faire.xlsx.columns.ColumnIdentifier

internal object TaxOptionalCells {
    private val IDENTIFIERS: Set<ColumnIdentifier> = setOf(REDUCED_TAX_RATE)

    fun isDroppable(identifier: ColumnIdentifier): Boolean = identifier in IDENTIFIERS
}
