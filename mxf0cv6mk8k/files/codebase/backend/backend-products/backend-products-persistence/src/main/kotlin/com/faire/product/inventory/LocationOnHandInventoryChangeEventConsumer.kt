package com.faire.product.inventory

import com.faire.catalogs.products.inventory.LocationInventoryKey
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
@Singleton
internal class LocationOnHandInventoryChangeEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductOptionLocationOnHandInventoryUnit,
        LocationOnHandInventoryChangeEvent,
        LocationInventoryKey,
        >() {

    override fun toEntityKey(event: LocationOnHandInventoryChangeEvent): LocationInventoryKey {
        return event.inventoryKey
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<LocationInventoryKey>,
    ): Map<LocationInventoryKey, DbBackendProductOptionLocationOnHandInventoryUnit> {
        return ProductOptionLocationOnHandInventoryUnitQueries.getEntities(
            session = session,
            keys = entityKeys,
        )
    }
}
