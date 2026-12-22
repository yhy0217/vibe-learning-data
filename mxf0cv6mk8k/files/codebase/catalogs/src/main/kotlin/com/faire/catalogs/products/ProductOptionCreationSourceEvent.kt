package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.data.Product

/**
 * A Event class to capture ProductOptionCreationSource
 */
@EventStreamName("product-option-creation-sources")
data class ProductOptionCreationSourceEvent(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val createdBy: Product.CreatedBy?,
    val createdByUserToken: Token<USER>?,
    val createdWith: Product.CreatedWith,
    val createdWithApiPartnerToken: Token<API_PARTNER>?,
    val brandToken: Token<BRAND>,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productOptionToken.id

    // always passing 0 here because this entity is immutable
    override val version = 0L
}
