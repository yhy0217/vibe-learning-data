package com.faire.catalogs.products.fulfillment

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy

/**
 * Represents the creation or update of a Product Option Fulfillment Strategy.
 *
 * This event is published when the fulfillment strategy for a product option changes,
 * typically when inventory arrives in Faire's warehouse (FULFILLED_BY_FAIRE) or
 * when inventory runs out (FULFILLED_BY_BRAND).
 */
@EventStreamName("product-option-fulfillment-strategies")
data class ProductOptionFulfillmentStrategyEvent(
    val productOptionToken: Token<PRODUCT_OPTION>,
    override val version: Long,
    val fulfillmentStrategy: ProductOptionFulfillmentStrategy,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productOptionToken.id
}
