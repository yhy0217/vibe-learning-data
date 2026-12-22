package com.faire.catalogs.products.inventory

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent

/**
 * This event represents changes to an inventory location — a brand warehouse or shipping origin that holds inventory.
 *
 * The source of this data is the `catalogs` service. Use this to keep a replica of location metadata.
 */
@EventStreamName("inventory-location-changes")
data class InventoryLocationEvent(
    override val token: Token<INVENTORY_LOCATION>,
    override val version: Long,
    val brandToken: Token<BRAND>,
    val brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>?,
    val displayName: String,
    val managedBy: InventoryLocationManagedBy,
) : VersionedEntityEvent, ExposedEntityEvent<INVENTORY_LOCATION>, CatalogsEvent {
    override fun shardingKey(): String = brandToken.id
}
