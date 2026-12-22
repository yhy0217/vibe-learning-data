package com.faire.shop_integration.authentication.shopify.impersonation.audit

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.vendor.amazon.KinesisRecord
import com.faire.writemode.WriteMode
import java.time.Instant
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

/**
 * Durable Shopify impersonation audit event for the Snowflake-backed
 * `shopify_impersonation_events` Firehose stream. There is no MySQL table for this
 * artifact.
 *
 * IP and User-Agent are not columns; join them from Datadog on `sid`.
 *
 * Query-side contract:
 * - Pair related records on `jti` with a grace window. Delivery is unordered, so
 *   callers must not assume event order.
 * - Dedupe on `jti` plus `event_type` because a `PutRecord` retry can double-record.
 */
internal data class ShopifyImpersonationEvent(
    val sid: String,
    val eventType: ShopifyImpersonationEventProto.EventType,
    val writeMode: WriteMode,
    val actorToken: String,
    val brandToken: String,
    val posLinkId: String? = null,
    val jti: String,
    val detail: String? = null,
    val outcome: String? = null,
    val occurredAt: Instant,
) : KinesisRecord, Wireable<ShopifyImpersonationEventProto> {
    override fun toWire(wireAdapter: WireAdapter): ShopifyImpersonationEventProto {
        return ShopifyImpersonationEventProto(
            sid = sid,
            event_type = eventType,
            write_mode = writeMode,
            actor_token = actorToken,
            brand_token = brandToken,
            pos_link_id = posLinkId,
            jti = jti,
            detail = detail,
            outcome = outcome,
            occurred_at = occurredAt.toEpochMilli(),
        )
    }
}
