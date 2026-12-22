package com.faire.catalogs.client.events

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Represents a brand-facing tag relation on a product.
 */
@EventStreamName("brand-product-tag-relations")
data class BrandProductTagRelationEvent(
    override val version: Long,
    val brandToken: Token<BRAND>,
    val deleted: Boolean,
    val productToken: Token<PRODUCT>,
    val brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id + brandProductTagToken.id
}
