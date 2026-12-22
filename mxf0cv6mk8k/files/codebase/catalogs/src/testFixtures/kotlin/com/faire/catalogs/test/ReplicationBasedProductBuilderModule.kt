package com.faire.catalogs.test

import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantityAdaptersModule

/**
 * Provides bindings for [ProductBuilder] through [ReplicationBasedProductBuilder] and other replication-based test
 * functionality.
 *
 * @see ReplicationBasedProductBuilderNoopEventHandlersModule
 */
object ReplicationBasedProductBuilderModule : KAbstractModule() {
    override fun configure() {
        install(InventoryQuantityAdaptersModule)
        bind<ProductBuilder>().to<ReplicationBasedProductBuilder>()
    }
}
