package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.data.Product

/**
 * Represents the creation of a Product Creation Source.
 */
@EventStreamName("product-creation-sources")
data class ProductCreationSourceEvent(
    val productToken: Token<PRODUCT>,
    val createdBy: Product.CreatedBy?,
    val createdByUserToken: Token<USER>?,
    val createdWith: Product.CreatedWith,
    val createdWithApiPartnerToken: Token<API_PARTNER>?,
    val brandToken: Token<BRAND>,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id

    // always passing 0 here because this entity is immutable
    override val version = 0L
}
