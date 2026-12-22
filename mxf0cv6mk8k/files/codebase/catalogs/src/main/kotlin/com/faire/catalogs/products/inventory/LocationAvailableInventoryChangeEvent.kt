package com.faire.catalogs.products.inventory

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.products.inventory.InventoryQuantity
import org.joda.time.DateTime

/**
 * This event represents changes to a product option's available units at a specific inventory location (in-stock level
 * minus any units reserved by a newly placed order).
 *
 * The source of this data is the `catalogs` service. Use this when per-location available units are needed
 * (e.g. search or layout).
 */
@EventStreamName("inventory-location-available-changes")
data class LocationAvailableInventoryChangeEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val inventoryLocationToken: Token<INVENTORY_LOCATION>,
    override val version: Long,
    val availableQuantity: InventoryQuantity,
    val updatedAt: DateTime,
) : VersionedEntityEvent, CatalogsEvent {
    val inventoryKey = LocationInventoryKey(
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = inventoryLocationToken,
    )

    override fun shardingKey(): String = productToken.id
}
