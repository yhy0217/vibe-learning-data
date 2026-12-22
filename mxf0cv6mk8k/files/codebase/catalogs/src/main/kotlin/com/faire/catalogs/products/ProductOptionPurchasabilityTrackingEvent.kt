package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import org.joda.time.DateTime

/**
 * Event representing changes to product option purchasability tracking.
 */
@EventStreamName("product-option-purchasability-tracking-events")
data class ProductOptionPurchasabilityTrackingEvent(
    override val version: Long,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val lastBecameUnpurchasableAt: DateTime?,
    val lastBecamePurchasableAt: DateTime?,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productOptionToken.id
}
