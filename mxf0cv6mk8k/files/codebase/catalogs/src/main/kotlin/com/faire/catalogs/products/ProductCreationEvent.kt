package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.product.ProductCreationSource
import org.joda.time.DateTime

/**
 * Event emitted when a product is created.
 */
@EventStreamName("product-creations")
data class ProductCreationEvent(
    val token: Token<PRODUCT>,
    val time: DateTime?,
    val source: ProductCreationSource,
    val brandToken: Token<BRAND>,
) : CatalogsEvent {
    override fun shardingKey(): String = token.id
}
