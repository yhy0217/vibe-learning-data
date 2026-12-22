package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.env.Env
import com.faire.proto.data.Shipment.TrackingStatus

private val NON_ALPHANUMERIC = Regex("[^A-Z0-9]")

private val statusKeywords = listOf(
    "OUTFORDELIVERY" to TrackingStatus.OUT_FOR_DELIVERY,
    "AVAILABLEFORPICKUP" to TrackingStatus.AVAILABLE_FOR_PICKUP,
    "RETURNTOSENDER" to TrackingStatus.RETURN_TO_SENDER,
    "PRETRANSIT" to TrackingStatus.PRE_TRANSIT,
    "INTRANSIT" to TrackingStatus.IN_TRANSIT,
    "DELIVERED" to TrackingStatus.DELIVERED,
    "FAILURE" to TrackingStatus.FAILURE,
    "CANCELLED" to TrackingStatus.CANCELLED,
)

object StagingTrackerStatusKeywords {
    fun resolveStatus(trackingCode: String): TrackingStatus? {
        val normalizedTrackingCode = trackingCode.uppercase().replace(NON_ALPHANUMERIC, "")
        return statusKeywords.firstOrNull { (keyword, _) -> normalizedTrackingCode.contains(keyword) }?.second
    }

    fun isStagingFakeTrackingCode(env: Env, trackingCode: String?): Boolean {
        if (!env.isStagingOrPrerelease || trackingCode.isNullOrBlank()) return false
        return resolveStatus(trackingCode) != null
    }
}
