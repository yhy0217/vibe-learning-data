package com.faire.shipments.jobs.update_shipments

import com.faire.core.jobqueue.MqJob
import com.faire.shipments.ShipmentTrackingUpdateEvent

/**
 * Job to handle a ShipmentTrackingUpdateEvent with retry logic for OptimisticLockException.
 */
internal data class ShipmentTrackingUpdateJob(
    val event: ShipmentTrackingUpdateEvent,
) : MqJob
