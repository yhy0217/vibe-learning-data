package com.faire.catalogs.inventory.persistence.entities

import com.faire.catalogs.inventory.persistence.entities.InventoryOnHandChangeHistoryLoggingFilter
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggingFilter
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.products.inventory.LocationAvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.PublishableEntityModule
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object ProductOptionInventoryEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogsProductOptionAvailableInventoryUnit::class,
        DbCatalogsProductOptionLocationAvailableInventoryUnit::class,
        DbCatalogsProductOptionLocationCommittedInventoryUnit::class,
        DbCatalogsProductOptionLocationOnHandInventoryUnit::class,
        DbCatalogsBrandShippingOrigin::class,
        DbInventoryLocation::class,
    )

    override fun configureOther() {
        bindSet<ProductChangeHistoryLoggingFilter> {
            to<InventoryOnHandChangeHistoryLoggingFilter>()
        }

        install(EventPublisherModule.create<AvailableInventoryChangeEvent>())
        install(PublishableEntityModule<DbCatalogsProductOptionAvailableInventoryUnit>())

        install(EventPublisherModule.create<InventoryLocationEvent>())
        install(PublishableEntityModule<DbInventoryLocation>())

        install(EventPublisherModule.create<LocationAvailableInventoryChangeEvent>())
        install(PublishableEntityModule<DbCatalogsProductOptionLocationAvailableInventoryUnit>())

        install(EventPublisherModule.create<LocationCommittedInventoryChangeEvent>())
        install(PublishableEntityModule<DbCatalogsProductOptionLocationCommittedInventoryUnit>())

        install(EventPublisherModule.create<LocationOnHandInventoryChangeEvent>())
        install(PublishableEntityModule<DbCatalogsProductOptionLocationOnHandInventoryUnit>())
    }
}
