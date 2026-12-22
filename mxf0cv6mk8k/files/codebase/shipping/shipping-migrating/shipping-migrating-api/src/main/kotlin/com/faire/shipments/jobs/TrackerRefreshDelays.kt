package com.faire.shipments.jobs

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.env.Env
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.shipments.jobs.UpdateOrderShipmentJob.Companion.UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS
import com.faire.vendor.easypost.shipment_tracking.StagingTrackerStatusKeywords

data class TrackerRefreshCandidate(
    val shipmentToken: Token<SHIPMENT>,
    val fulfillmentMethod: FulfillmentMethod,
    val trackingCode: String?,
)

object TrackerRefreshDelays {
    fun groupByDelayHours(
        env: Env,
        candidates: List<TrackerRefreshCandidate>,
        batchFulfillmentMethods: Collection<FulfillmentMethod> = candidates.map { it.fulfillmentMethod },
    ): Map<Int, List<Token<SHIPMENT>>> {
        val delayHoursForBatch = if (batchFulfillmentMethods.any { it.hasDelayedCreateUpdate() }) {
            UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS
        } else {
            0
        }
        return candidates.groupBy(
            keySelector = { candidate ->
                if (StagingTrackerStatusKeywords.isStagingFakeTrackingCode(env, candidate.trackingCode)) {
                    0
                } else {
                    delayHoursForBatch
                }
            },
            valueTransform = { it.shipmentToken },
        )
    }
}
