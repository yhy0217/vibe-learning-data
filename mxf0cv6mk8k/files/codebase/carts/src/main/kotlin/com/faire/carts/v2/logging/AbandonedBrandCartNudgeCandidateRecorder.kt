package com.faire.carts.v2.logging

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.proto.carts.AbandonedBrandCartNudgeCandidateLog
import com.faire.proto.carts.AbandonedBrandCartNudgePromoLog
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.ABANDONED_BRAND_CART_NUDGE_CANDIDATES_STREAM_NAME
import com.faire.vendor.amazon.KinesisRecord
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class AbandonedBrandCartNudgeCandidateRecorder @Inject constructor() :
    BatchedKinesisFirehoseRecorder<AbandonedBrandCartNudgeCandidateRecord>(
        DeliveryStreamName.withProduction(ABANDONED_BRAND_CART_NUDGE_CANDIDATES_STREAM_NAME),
    )

internal data class AbandonedBrandCartNudgeCandidateRecord(
    val nudgeRequestId: String,
    val requestedAt: Instant,
    val brandCartToken: String,
    val brandToken: String,
    val fulfilledByFaireBenefitsType: String?,
    val lastUpdatedByRetailerAt: Instant?,
    val lastItemAddedAt: Instant?,
    val nudgeAcknowledgedAt: Instant?,
    val promos: List<AbandonedBrandCartNudgePromo>,
    val pickedBy: List<String>,
) : KinesisRecord, Wireable<AbandonedBrandCartNudgeCandidateLog> {
    override fun toWire(wireAdapter: WireAdapter): AbandonedBrandCartNudgeCandidateLog {
        return AbandonedBrandCartNudgeCandidateLog(
            nudge_request_id = nudgeRequestId,
            requested_at = requestedAt.toEpochMilli(),
            brand_cart_token = brandCartToken,
            brand_token = brandToken,
            fulfilled_by_faire_benefits_type = fulfilledByFaireBenefitsType,
            last_updated_by_retailer_at = lastUpdatedByRetailerAt?.toEpochMilli(),
            last_item_added_at = lastItemAddedAt?.toEpochMilli(),
            nudge_acknowledged_at = nudgeAcknowledgedAt?.toEpochMilli(),
            promos = promos.map { it.toWire() },
            picked_by = pickedBy,
        )
    }
}

internal data class AbandonedBrandCartNudgePromo(
    val program: String,
    val startedAt: Instant?,
    val endsAt: Instant?,
    val maxDiscountBps: Long?,
) {
    fun toWire(): AbandonedBrandCartNudgePromoLog {
        return AbandonedBrandCartNudgePromoLog(
            program = program,
            started_at = startedAt?.toEpochMilli(),
            ends_at = endsAt?.toEpochMilli(),
            max_discount_bps = maxDiscountBps,
        )
    }
}
