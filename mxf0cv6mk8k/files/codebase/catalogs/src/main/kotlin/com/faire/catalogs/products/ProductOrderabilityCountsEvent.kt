package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Represents the data for a product orderability count.
 */
@EventStreamName("product-orderability-counts")
data class ProductOrderabilityCountsEvent(
    val productToken: Token<PRODUCT>,
    val preorderableOptionsCount: Long,
    val immediatelyOrderableOptionsCount: Long,
    override val version: Long,
    val brandToken: Token<BRAND>,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
