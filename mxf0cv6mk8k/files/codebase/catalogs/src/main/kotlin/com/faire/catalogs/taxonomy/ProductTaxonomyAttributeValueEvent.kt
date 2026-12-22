package com.faire.catalogs.taxonomy

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.ProductAttributeValueSource

/**
 * Event representing product taxonomy attribute value information.
 */
@EventStreamName("product-taxonomy-attribute-values")
data class ProductTaxonomyAttributeValueEvent(
    override val version: Long,
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
    val intValue: Long? = null,
    val strValue: String? = null,
    val deleted: Boolean,
    val source: ProductAttributeValueSource,
    val strValueLocalizableStringId: LocalizableStringIdentifier? = null,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
