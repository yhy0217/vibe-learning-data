package com.faire.catalogs.taxonomy

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Event to assure data replication of the map of variants to attribute value data
 */
@EventStreamName("product-variation-map-entry-value-attribute-values")
data class ProductVariationMapEntryValueAttributeValueEvent(
    val brandToken: Token<BRAND>,
    override val version: Long,
    val deleted: Boolean,
    val productToken: Token<PRODUCT>,
    val productVariationName: String,
    val productVariationValue: String,
    val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
) : CatalogsEvent, VersionedEntityEvent {
    override fun shardingKey(): String {
        return "${productToken.id}_${productVariationName}_$productVariationValue"
    }
}
