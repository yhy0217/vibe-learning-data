package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.product.ProductCreationSource
import org.joda.time.DateTime

/**
 * Event published when a product option is created.
 */
@EventStreamName("product-option-creations")
data class ProductOptionCreationEvent(
    val token: Token<PRODUCT_OPTION>,
    val time: DateTime?,
    val source: ProductCreationSource,
    val brandToken: Token<BRAND>,
) : CatalogsEvent {
    override fun shardingKey(): String = token.id
}
