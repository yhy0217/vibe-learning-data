package com.faire.shipping.trackers.actions

import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.vendor.easypost.shipment_tracking.RealEasyPostShipmentTrackingApi.Companion.UNKNOWN_ERROR_CODE
import com.faire.vendor.easypost.shipment_tracking.StagingTrackerStatusKeywords
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TRACKER_NOT_FOUND_ERROR_CODE = "TRACKER.NOT_FOUND"
private const val TRACKER_INVALID_PARAMS_ERROR_CODE = "TRACKER.INVALID_PARAMS"

private val trackingCodeOverrides = listOf(
    TrackingCodeOverride(
        keyword = "not found",
        validationResult = ShipmentTrackingValidity.OTHER_ERROR,
        vendorErrorCode = TRACKER_NOT_FOUND_ERROR_CODE,
    ),
    TrackingCodeOverride(
        keyword = "invalid",
        validationResult = ShipmentTrackingValidity.INVALID_TRACKING_CODE,
        vendorErrorCode = null,
    ),
    TrackingCodeOverride(
        keyword = "unknown",
        validationResult = ShipmentTrackingValidity.UNRECOGNIZED_CARRIER,
        vendorErrorCode = null,
    ),
    TrackingCodeOverride(
        keyword = "transient",
        validationResult = ShipmentTrackingValidity.TRANSIENT_ERROR,
        vendorErrorCode = UNKNOWN_ERROR_CODE,
    ),
    TrackingCodeOverride(
        keyword = "other",
        validationResult = ShipmentTrackingValidity.OTHER_ERROR,
        vendorErrorCode = TRACKER_INVALID_PARAMS_ERROR_CODE,
    ),
    TrackingCodeOverride(
        keyword = "valid",
        validationResult = ShipmentTrackingValidity.VALID,
        vendorErrorCode = null,
    ),
)

@Singleton
internal class StagingTrackingCodeOverrideResolver @Inject constructor() {
    fun resolve(
        trackingCode: String,
        allowTrackerStateKeywords: Boolean = true,
    ): ResolvedTrackingOverride? {
        val matchedOverride = trackingCodeOverrides.firstOrNull { trackingCodeOverride ->
            trackingCode.contains(other = trackingCodeOverride.keyword, ignoreCase = true)
        }
        if (matchedOverride != null) {
            return ResolvedTrackingOverride(
                validationResult = matchedOverride.validationResult,
                vendorErrorCode = matchedOverride.vendorErrorCode,
            )
        }

        if (!allowTrackerStateKeywords) return null
        return StagingTrackerStatusKeywords.resolveStatus(trackingCode)?.let {
            ResolvedTrackingOverride(
                validationResult = ShipmentTrackingValidity.VALID,
                vendorErrorCode = null,
            )
        }
    }
}

private data class TrackingCodeOverride(
    val keyword: String,
    val validationResult: ShipmentTrackingValidity,
    val vendorErrorCode: String?,
)

internal data class ResolvedTrackingOverride(
    val validationResult: ShipmentTrackingValidity,
    val vendorErrorCode: String?,
)
