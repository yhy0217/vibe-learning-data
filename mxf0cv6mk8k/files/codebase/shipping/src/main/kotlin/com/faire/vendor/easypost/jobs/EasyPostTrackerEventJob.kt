package com.faire.vendor.easypost.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.proto.easypost.EasyPostTrackerEvent

/**
 * Job to handle an EasyPost tracker event and update the shipment with the tracking information received.
 */
internal data class EasyPostTrackerEventJob(
    val trackerEvent: EasyPostTrackerEvent,
) : MqJob
