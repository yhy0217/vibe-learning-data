package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.persistence.entities.ProductOptionInventoryEntitiesModule
import com.faire.core.misk.inject.KAbstractModule

/**
 * Provides a single module for the inventory service.
 */
object CatalogsInventoryServiceModule : KAbstractModule() {
    override fun configure() {
        install(ProductOptionInventoryEntitiesModule)
    }
}
