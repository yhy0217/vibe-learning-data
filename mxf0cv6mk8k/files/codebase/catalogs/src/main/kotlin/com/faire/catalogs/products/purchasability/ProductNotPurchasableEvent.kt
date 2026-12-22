package com.faire.catalogs.products.purchasability

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.data.Product

/**
 * Published when a product's lifecycle state or product state changes to a state where it is no longer purchasable.
 * i.e. not published or not for sale.
 */
@EventStreamName("product-not-purchasables")
data class ProductNotPurchasableEvent(
    override val token: Token<PRODUCT>,
    override val version: Long,
    val brandToken: Token<BRAND>,
    val lifecycleState: Product.LifecycleState,
    val productState: Product.State,
) : VersionedEntityEvent, ExposedEntityEvent<PRODUCT>, CatalogsEvent {
    override fun shardingKey(): String = token.id
}
