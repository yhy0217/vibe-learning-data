package com.faire.shipments.backend_views

import com.faire.proto.data.Shipment.TrackingStatus

/**
 * `@SerializeAsJson` shape of the `shipment_trackers.tracked_statuses` column, shared by every entity mapped to that
 * table. The `statuses` property name is the on-disk contract and must not be renamed.
 */
data class TrackedStatuses(
    val statuses: Set<TrackingStatus> = setOf(),
)
