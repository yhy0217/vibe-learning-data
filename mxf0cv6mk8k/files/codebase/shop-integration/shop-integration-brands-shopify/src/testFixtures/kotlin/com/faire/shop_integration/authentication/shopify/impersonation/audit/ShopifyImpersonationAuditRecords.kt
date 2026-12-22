package com.faire.shop_integration.authentication.shopify.impersonation.audit

import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient

/**
 * Reads impersonation audit events back out of the shared Firehose fake.
 *
 * `DeliveryStreamName.getDeliveryStreamName` returns the unprefixed production name in `Env.TEST` as well as in
 * production, so the production spelling is the key a test has to look under.
 */
internal object ShopifyImpersonationAuditRecords {
    const val DELIVERY_STREAM_NAME = "production-shopify_impersonation_events"

    fun recordedOn(client: FakeKinesisFirehoseClient): List<ShopifyImpersonationEvent> {
        return client.getRecordsOrEmpty(DELIVERY_STREAM_NAME).filterIsInstance<ShopifyImpersonationEvent>()
    }

    /** Stands in for `addRecordAndAwaitAck` when the Firehose sink is the one that has to acknowledge. */
    fun acknowledgedBy(client: KinesisFirehoseClient): (ShopifyImpersonationEvent) -> Unit = { event ->
        check(client.putRecords(DELIVERY_STREAM_NAME, listOf(event))) { "Firehose did not acknowledge the record" }
    }
}
