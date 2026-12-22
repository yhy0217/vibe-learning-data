package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class TestAvailableInventoryChangeEventConsumer @Inject constructor() :
    BatchEventConsumer<AvailableInventoryChangeEvent> {
    override fun consumeBatch(events: List<AvailableInventoryChangeEvent>) {
    }
}
