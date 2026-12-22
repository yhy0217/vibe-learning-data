package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.product.ProductCreationSource
import org.joda.time.DateTime

/**
 * Event published when a product is updated, containing the update source
 */
@EventStreamName("product-update-sources")
data class ProductUpdateSourceEvent(
    val productToken: Token<PRODUCT>,
    val source: ProductCreationSource,
    val updatedProductVersion: Long,
    val productUpdatedAt: DateTime,
    val brandToken: Token<BRAND>,
) : CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
