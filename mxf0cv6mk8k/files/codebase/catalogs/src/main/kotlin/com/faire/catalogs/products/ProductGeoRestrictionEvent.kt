package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.data.StateOrProvince
import com.faire.proto.products.ProductGeoRestrictionScope

/**
 * Represents the creation or update of a product geo restriction.
 */
@EventStreamName("product-geo-restrictions")
data class ProductGeoRestrictionEvent(
    override val version: Long,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val country: Country,
    val stateOrProvince: StateOrProvince?,
    val restrictionScope: ProductGeoRestrictionScope,
    val isActive: Boolean,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
