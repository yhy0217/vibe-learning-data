package com.faire.catalogs.persistence.service

import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.WriteSession

object ProductOptionInventorySignalsWriter {
    const val PRODUCT_OPTION_INVENTORY_SIGNALS_PKEY = "product_option_inventory_signals_pkey"

    data class UpsertResult(
        val signal: DbCatalogProductOptionInventorySignals,
        /** True when the persisted row's `(inventoryStatus, isSellingFast)` differs from what was computed. */
        val changed: Boolean,
    )

    fun upsert(
        session: WriteSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryStatus: ProductOptionInventoryStatus,
        isSellingFast: Boolean,
    ): UpsertResult {
        val dbExisting = ProductOptionInventorySignalsQueries.findByTokenOrNull(session, productOptionToken)
        return if (dbExisting != null) {
            val changed = dbExisting.inventoryStatus != inventoryStatus ||
                dbExisting.isSellingFast != isSellingFast
            if (changed) {
                dbExisting.inventoryStatus = inventoryStatus
                dbExisting.isSellingFast = isSellingFast
                session.update(dbExisting)
            }
            UpsertResult(signal = dbExisting, changed = changed)
        } else {
            val dbSignals = DbCatalogProductOptionInventorySignals(
                productOptionToken = productOptionToken,
                inventoryStatus = inventoryStatus,
                isSellingFast = isSellingFast,
            )
            session.save(dbSignals)
            UpsertResult(signal = dbSignals, changed = true)
        }
    }
}
