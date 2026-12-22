package com.faire.catalogs.client.events

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import org.joda.time.DateTime

@TagProductArea(ProductArea.RETAILER_BACKORDERS)
@EventStreamName("catalogs-backorder-product-options")
data class BackorderProductOptionsEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val options: Map<Token<PRODUCT_OPTION>, DateTime>,
    val changeSource: ProductCreationSource? = null,
) : Event {
    override fun shardingKey(): String = "${brandToken.id}-${productToken.id}"
}
