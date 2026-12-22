package com.faire.product.inventory

import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationInventoryKey
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class LocationCommittedInventoryChangeEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductOptionLocationCommittedInventoryUnit,
        LocationCommittedInventoryChangeEvent,
        LocationInventoryKey,
        >() {

    override fun toEntityKey(event: LocationCommittedInventoryChangeEvent): LocationInventoryKey {
        return event.inventoryKey
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<LocationInventoryKey>,
    ): Map<LocationInventoryKey, DbBackendProductOptionLocationCommittedInventoryUnit> {
        return ProductOptionLocationCommittedInventoryUnitQueries.getEntities(
            session = session,
            keys = entityKeys,
        )
    }
}
