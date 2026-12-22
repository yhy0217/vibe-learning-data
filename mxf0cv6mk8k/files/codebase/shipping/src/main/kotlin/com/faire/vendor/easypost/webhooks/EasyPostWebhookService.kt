package com.faire.vendor.easypost.webhooks

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.easypost.EasyPostTrackerEvent
import com.faire.vendor.easypost.jobs.EasyPostTrackerEventJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class EasyPostWebhookService @Inject constructor(
    private val jobPublisher: JobPublisher,
) {
    fun handleTrackerEvent(event: EasyPostTrackerEvent): Boolean {
        if (!isValidTrackerEvent(event)) {
            logger.info("Skipping EasyPost event of type: ${event.description}")
            return true
        }

        jobPublisher.publish(EasyPostTrackerEventJob(event))
        return true
    }

    private fun isValidTrackerEvent(event: EasyPostTrackerEvent): Boolean {
        val isTrackerEvent = event.description?.startsWith("tracker.") == true
        val hasResult = event.result != null
        return isTrackerEvent && hasResult
    }
}
