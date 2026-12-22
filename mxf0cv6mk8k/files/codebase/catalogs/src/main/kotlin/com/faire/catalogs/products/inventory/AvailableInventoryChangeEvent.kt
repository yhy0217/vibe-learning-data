package com.faire.catalogs.products.inventory

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import org.joda.time.DateTime

/**
 * This event represents changes to a product option's availableUnits (in-stock level minus any units reserved by a
 * newly placed order).
 *
 * The source of this data is the orders service (backend/monolith for now), and this event is intended to be consumed
 * by services that need to know about a product option's available units (e.g. search or carts).
 */
@EventStreamName("inventory-available-changes")
data class AvailableInventoryChangeEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    /**
     * The version of the DbProductOptionInventoryUnit row that triggered this event.
     */
    override val version: Long,
    val availableQuantity: InventoryQuantity,
    val updatedAt: DateTime,
) : VersionedEntityEvent, ExposedEntityEvent<PRODUCT_OPTION>, CatalogsEvent {
    override val token: Token<PRODUCT_OPTION> = productOptionToken

    val inventoryKey: OptionInventoryKey
        get() = OptionInventoryKey(productToken, productOptionToken)

    /**
     * Shard by product token so we group by product in batched event consumption.
     */
    override fun shardingKey(): String = productToken.id
}
