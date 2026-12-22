package com.faire.catalogs.taxonomy

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.data.ProductTaxonomyTypeSource

/**
 * Event for product taxonomy type source.
 */
@EventStreamName("product-taxonomy-type-sources")
data class ProductTaxonomyTypeSourceEvent(
    override val version: Long,
    val productToken: Token<PRODUCT>,
    val status: ProductTaxonomyTypeSource.Status,
    val brandToken: Token<BRAND>,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String {
        return productToken.id
    }
}
