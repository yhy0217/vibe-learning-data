package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Carries the product-level lead-time override from catalogs to the replicas.
 *
 * Lead-time overrides are a standalone, product-level construct (1:1 with product), so this is its
 * own event rather than an extension of [ProductCustomizationEvent] (which is per-field, 1:N).
 * Absence of an event for a product means no override applies. A bound may be null when only the
 * other bound is overridden.
 *
 * [deleted] is the canonical deletion signal. Consumers must check this flag directly rather than
 * inferring deletion from null bounds. The bound fields always reflect the values stored in the
 * source row (including values at the time of deletion), so the event is fully informative.
 */
@EventStreamName("product-lead-times")
data class ProductLeadTimeEvent(
    override val version: Long,
    val productToken: Token<PRODUCT>,
    val deleted: Boolean = false,
    val lowerBoundLeadTimeDays: Long?,
    val upperBoundLeadTimeDays: Long?,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
