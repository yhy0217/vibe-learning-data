package com.faire.carts.v2.logging

import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest.NudgeType
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.proto.carts.AbandonedBrandCartNudgeRequestLog
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.ABANDONED_BRAND_CART_NUDGE_REQUESTS_STREAM_NAME
import com.faire.vendor.amazon.KinesisRecord
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class AbandonedBrandCartNudgeRequestRecorder @Inject constructor() :
    BatchedKinesisFirehoseRecorder<AbandonedBrandCartNudgeRequestRecord>(
        DeliveryStreamName.withProduction(ABANDONED_BRAND_CART_NUDGE_REQUESTS_STREAM_NAME),
    )

internal data class AbandonedBrandCartNudgeRequestRecord(
    val nudgeRequestId: String,
    val retailerToken: String,
    val cartToken: String,
    val requestedAt: Instant,
    val candidateCount: Int,
    val nudgeReturned: Boolean,
    val selectedType: NudgeType?,
    val selectedBrandCartToken: String?,
) : KinesisRecord, Wireable<AbandonedBrandCartNudgeRequestLog> {
    override fun toWire(wireAdapter: WireAdapter): AbandonedBrandCartNudgeRequestLog {
        return AbandonedBrandCartNudgeRequestLog(
            nudge_request_id = nudgeRequestId,
            retailer_token = retailerToken,
            cart_token = cartToken,
            requested_at = requestedAt.toEpochMilli(),
            candidate_count = candidateCount,
            nudge_returned = nudgeReturned,
            selected_type = selectedType?.name,
            selected_brand_cart_token = selectedBrandCartToken,
        )
    }
}
