package com.faire.shipping.backend_views

import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingInventoryLocationMysqlTestReplicationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbTestShippingInventoryLocation,
        InventoryLocationEvent,
        INVENTORY_LOCATION,
        >()
