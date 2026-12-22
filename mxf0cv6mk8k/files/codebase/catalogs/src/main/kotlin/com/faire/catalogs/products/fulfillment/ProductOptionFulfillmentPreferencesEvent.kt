package com.faire.catalogs.products.fulfillment

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior

/**
 * Published when the fulfillment preferences for a product option change.
 *
 * Mirrors `ProductOptionFulfillmentStrategyEvent`. The event carries `brandToken` so consumers can apply per-brand
 * filters without an extra fetch, and `productToken` so consumers can call `ListProducts` directly.
 */
@EventStreamName("product-option-fulfillment-preferences")
data class ProductOptionFulfillmentPreferencesEvent(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    override val version: Long,
    val fulfilledByFaireOutOfStockBehavior: FulfilledByFaireOutOfStockBehavior? = null,
    val fulfillmentBarcodes: List<String> = listOf(),
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productOptionToken.id
}
