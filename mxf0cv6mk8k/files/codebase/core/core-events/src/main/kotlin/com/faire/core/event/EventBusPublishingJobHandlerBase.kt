package com.faire.core.event

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea

private const val TAG_EVENT_COUNT = "event.count"
private const val TAG_EVENT_ERROR_CLASS = "event.error_class"
private const val TAG_EVENT_STREAM = "event.stream"

private val logger = Logger.getLogger(ProductArea.EVENTS)

abstract class EventBusPublishingJobHandlerBase<J : MqJob> : JobHandler<J> {

    override fun onDeadLettered(
        job: J,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        val overriddenMetricTags = defaultMetricTags.copy(
            productArea = getProductArea(job) ?: defaultMetricTags.productArea,
            identifier = getIdentifier(job),
        )
        // If there were publishing errors from the event bus, log error details
        val eventBusPublishException = jobRun.cause as? EventBusPublishException
            ?: return overriddenMetricTags

        for ((errorName, count) in eventBusPublishException.getErrorCounts()) {
            logger.error(
                jobRun.cause!!,
                "Event bus publishing errors caused job to fail",
                mapOf(
                    TAG_EVENT_COUNT to count,
                    TAG_EVENT_ERROR_CLASS to errorName,
                    TAG_EVENT_STREAM to eventBusPublishException.getStreamName().toString(),
                ),
            )
        }

        return overriddenMetricTags
    }

    protected abstract fun getProductArea(job: J): ProductArea?
    protected abstract fun getIdentifier(job: J): String
}
