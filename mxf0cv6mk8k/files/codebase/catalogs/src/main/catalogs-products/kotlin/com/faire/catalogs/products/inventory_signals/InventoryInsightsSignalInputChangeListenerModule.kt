package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.products.inventory_signals.service.BrandLowStockLeadTimeChangeListener
import com.faire.catalogs.products.inventory_signals.service.InventoryInsightsSignalInputChangeHibernateEventListener
import com.faire.catalogs.products.inventory_signals.service.InventorySignalUpdateListener
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import org.hibernate.event.spi.EventType

/**
 * Wires the Hibernate event listeners that detect changes to inventory-signal inputs and publish
 * recompute jobs:
 *
 * - [InventoryInsightsSignalInputChangeHibernateEventListener] for POST_INSERT / POST_UPDATE /
 *   POST_DELETE on the units-sold materialization table (`DbCatalogProductOptionUnitsSold`).
 * - [InventorySignalUpdateListener] for POST_UPDATE on `DbCatalogsProductOptionAvailableInventoryUnit` and
 *   `DbCatalogProductOption` (backordered-until-date / brand availability).
 * - [BrandLowStockLeadTimeChangeListener] for POST_UPDATE on `DbCatalogBrand`.
 */
internal object InventoryInsightsSignalInputChangeListenerModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<InventoryInsightsSignalInputChangeHibernateEventListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                    EventType.POST_DELETE,
                )
                bindListener<InventorySignalUpdateListener>(
                    EventType.POST_UPDATE,
                )
                bindListener<BrandLowStockLeadTimeChangeListener>(
                    EventType.POST_UPDATE,
                )
            }
        })
    }
}
