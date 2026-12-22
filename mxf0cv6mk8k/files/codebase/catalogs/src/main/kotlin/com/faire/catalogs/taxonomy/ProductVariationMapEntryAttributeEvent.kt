package com.faire.catalogs.taxonomy

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Event to assure data replication of the map of variants to attributes
 */
@EventStreamName("product-variation-map-entry-attributes")
data class ProductVariationMapEntryAttributeEvent(
    override val version: Long,
    val deleted: Boolean,
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val productVariationName: String,
    val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
) : CatalogsEvent, VersionedEntityEvent {
    override fun shardingKey(): String {
        return "${productToken.id}_$productVariationName"
    }
}
