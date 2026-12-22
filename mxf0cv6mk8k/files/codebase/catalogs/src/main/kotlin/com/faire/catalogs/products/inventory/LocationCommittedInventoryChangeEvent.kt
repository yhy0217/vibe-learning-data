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

/**
 * This event represents changes to a product option's committed quantity at a specific inventory location. This
 * accounts for inventory that Faire has "committed" to selling at that location. This is used to compute the available
 * inventory.
 *
 * The source of this data is the `catalogs` service. Use this to compute available units at a location.
 *
 * @see LocationAvailableInventoryChangeEvent
 */
@EventStreamName("inventory-location-committed-changes")
data class LocationCommittedInventoryChangeEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val inventoryLocationToken: Token<INVENTORY_LOCATION>,
    override val version: Long,
    val committedQuantity: InventoryQuantity.Quantity,
) : VersionedEntityEvent, CatalogsEvent {
    val inventoryKey = LocationInventoryKey(
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = inventoryLocationToken,
    )

    override fun shardingKey(): String = productToken.id
}
