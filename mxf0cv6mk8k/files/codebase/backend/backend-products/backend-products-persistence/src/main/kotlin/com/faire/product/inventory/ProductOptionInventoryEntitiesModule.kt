// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.inventory

import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object ProductOptionInventoryEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBackendProductOptionInventoryUnit::class,
        DbBackendInventoryLocation::class,
        DbBackendProductOptionLocationOnHandInventoryUnit::class,
        DbBackendProductOptionLocationCommittedInventoryUnit::class,
        DbBackendProductOptionLocationAvailableInventoryUnit::class,
    )

    override fun configureOther() {
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbBackendInventoryLocation,
                    InventoryLocationEvent,
                    INVENTORY_LOCATION,
                    >,
                >(batchSize = 100),
        )
        install(BatchEventConsumerModule.create<LocationOnHandInventoryChangeEventConsumer>(batchSize = 100))
        install(BatchEventConsumerModule.create<LocationCommittedInventoryChangeEventConsumer>(batchSize = 100))
    }
}
