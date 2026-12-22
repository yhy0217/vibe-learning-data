package com.faire.catalogs.taxonomy

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.proto.data.ProductAttributeValueSource

/**
 * This is the Event to sync ProductAttributeValue localized fields
 */
@EventStreamName("product-taxonomy-attribute-values-localized-data")
data class ProductTaxonomyAttributeValueLocalizedDataEvent(
    override val version: Long,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
    val taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
    val source: ProductAttributeValueSource,
    val localeKey: LocaleKey,
    val strValueTranslation: Translation?,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
