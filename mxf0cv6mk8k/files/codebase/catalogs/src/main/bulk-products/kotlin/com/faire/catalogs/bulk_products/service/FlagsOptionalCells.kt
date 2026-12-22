package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.BEST_SELLER
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CONTINUE_SELLING_OUT_OF_STOCK
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE
import com.faire.xlsx.columns.ColumnIdentifier

internal object FlagsOptionalCells {
    private val IDENTIFIERS: Set<ColumnIdentifier> = setOf(
        BEST_SELLER,
        CONTINUE_SELLING_OUT_OF_STOCK,
        KEEP_ACTIVE_PAST_ORDER_BY_DATE,
    )

    fun isDroppable(identifier: ColumnIdentifier): Boolean = identifier in IDENTIFIERS
}
