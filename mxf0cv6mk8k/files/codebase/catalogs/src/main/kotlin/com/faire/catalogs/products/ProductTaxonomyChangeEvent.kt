package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.EventStreamName
import com.faire.proto.data.ProductTaxonomyTypeSource

/**
 * Represents a taxonomy type change on a product.
 */
@EventStreamName("product-taxonomy-changes")
data class ProductTaxonomyChangeEvent(
    val productToken: Token<PRODUCT>,
    val oldTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val newTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
    val brandToken: Token<BRAND>,
) : CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
