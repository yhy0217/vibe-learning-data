package com.faire.shipments.event_consumers

import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.persistence.entities.DbShippingInventoryLocation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingInventoryLocationBatchReplicatedEntityEventConsumer @Inject constructor() :
    CrdbBatchReplicatedExposedEntityEventConsumer<
        DbShippingInventoryLocation,
        InventoryLocationEvent,
        INVENTORY_LOCATION,
        >()
