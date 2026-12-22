package com.faire.catalogs.client.events

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName

/**
 * Event published when a product or product option is back in stock.
 */
@EventStreamName("products-back-in-stock-notifications")
data class BackInStockNotificationEvent(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>? = null,
    val brandToken: Token<BRAND>,
) : CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
