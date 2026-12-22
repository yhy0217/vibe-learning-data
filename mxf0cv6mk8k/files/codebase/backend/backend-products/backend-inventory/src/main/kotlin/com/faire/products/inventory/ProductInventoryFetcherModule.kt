// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.core.misk.inject.KAbstractModule
import com.faire.orders.events.OrderEventsModule
import com.faire.persistence.HibernateModule
import com.faire.products.inventory.ProductInventoryModule.to
import com.faire.settings.bindServiceSettingChangeListener
import org.hibernate.event.spi.EventType

object ProductInventoryFetcherModule : KAbstractModule() {
    override fun configure() {
        install(OrderingProductInventoryCacheTtlModule)

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<AvailableUnitsChangeCacheInvalidationHibernateListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
            }
        })

        binder().bindServiceSettingChangeListener(OrderingProductInventorySetting.REDIS_INVENTORY_CACHE_TTL)
            .to<OrderingProductInventorySettingChangeListener>()

        install(object : OrderEventsModule() {
            override fun configureListeners() {
                bindSynchronousEventListener().to<InventoryUpdatingOrderEventListener>()
            }
        })
    }
}
