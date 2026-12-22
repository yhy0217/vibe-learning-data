package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.products.inventory_signals.metrics.RecomputeProductInventorySignalsMetric
import com.faire.persistence.WriteSession

/** Rolls each non-deleted option's signal up into a single product-level signal row. */
internal object ProductInventorySignalRecomputer {

    internal const val PRODUCT_INVENTORY_SIGNALS_PKEY = "product_inventory_signals_pkey"

    private val inventorySignalsFactory = DbCatalogProductInventorySignals.Factory()

    fun recomputeAndUpsert(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        computationService: InventorySignalComputationService,
        transitionRecorder: InventoryAlertTransitionRecorder? = null,
    ): ProductInventoryStatus? {
        val nonDeleted = dbProduct.getNonDeletedOptions()
        val signalsByToken = ProductOptionInventorySignalsQueries
            .findByTokens(session, nonDeleted.mapTo(mutableSetOf()) { it.token })
            .associateBy { it.token }
        val optionSignals = nonDeleted.mapNotNull { signalsByToken[it.token] }
        val statuses = optionSignals.map { it.inventoryStatus }
        val sellingFast = optionSignals.map { it.isSellingFast }

        val newStatus = computationService.recomputeInventoryStatusForProduct(statuses)
        val newSellingFast = computationService.recomputeSellingFastForProduct(sellingFast)

        val dbExistingSignals = ProductInventorySignalsQueries.findByTokenOrNull(session, dbProduct.token)
        val unchanged = dbExistingSignals != null &&
            dbExistingSignals.inventoryStatus == newStatus &&
            dbExistingSignals.isSellingFast == newSellingFast

        RecomputeProductInventorySignalsMetric.record(skipIfUnchanged = unchanged)

        if (unchanged) {
            return null
        }

        if (dbExistingSignals != null) {
            val recordedToStatus = transitionRecorder?.maybeRecord(
                session = session,
                dbProduct = dbProduct,
                fromStatus = dbExistingSignals.inventoryStatus,
                toStatus = newStatus,
            )
            dbExistingSignals.updateInventorySignals(inventoryStatus = newStatus, isSellingFast = newSellingFast)
            session.update(dbExistingSignals)
            return recordedToStatus
        } else {
            inventorySignalsFactory.create(
                session = session,
                productToken = dbProduct.token,
                inventoryStatus = newStatus,
                isSellingFast = newSellingFast,
            )
            return null
        }
    }
}
