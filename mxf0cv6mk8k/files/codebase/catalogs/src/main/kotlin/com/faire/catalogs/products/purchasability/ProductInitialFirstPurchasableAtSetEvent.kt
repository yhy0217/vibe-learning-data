package com.faire.catalogs.products.purchasability

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import org.joda.time.DateTime

/**
 * Published when a product first is classified as purchasable (i.e. published and for sale).
 */
@EventStreamName("product-initial-first-purchasable-at-sets")
data class ProductInitialFirstPurchasableAtSetEvent(
    override val token: Token<PRODUCT>,
    override val version: Long,
    val brandToken: Token<BRAND>,
    val firstPurchasableAt: DateTime,
) : VersionedEntityEvent, ExposedEntityEvent<PRODUCT>, CatalogsEvent {
    override fun shardingKey(): String = token.id
}
