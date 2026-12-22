package com.faire.vendor.sapient.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.proto.sapient.SapientWebhookEvent

/**
 * Job to handle a Sapient tracker event and update the shipment with the tracking information received.
 */
internal data class SapientTrackerEventJob(
    val sapientWebhookBody: List<SapientWebhookEvent>,
) : MqJob
