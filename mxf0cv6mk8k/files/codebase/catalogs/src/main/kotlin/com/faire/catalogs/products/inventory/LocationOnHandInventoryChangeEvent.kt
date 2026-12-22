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
 * This event represents changes to a product option's on-hand quantity at a specific inventory location. This is the
 * Brand's known "on-shelf" amount at that location. This value is used to compute how many units can be sold via
 * "available units" (see: [LocationAvailableInventoryChangeEvent]).
 *
 * The source of this data is the `catalogs` service. Use this to compute available units at a location, or when
 * on-shelf quantity is needed rather than sellable quantity.
 */
@EventStreamName("inventory-location-on-hand-changes")
data class LocationOnHandInventoryChangeEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val inventoryLocationToken: Token<INVENTORY_LOCATION>,
    override val version: Long,
    val onHandQuantity: InventoryQuantity,
) : VersionedEntityEvent, CatalogsEvent {
    val inventoryKey = LocationInventoryKey(
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = inventoryLocationToken,
    )

    override fun shardingKey(): String = productToken.id
}
