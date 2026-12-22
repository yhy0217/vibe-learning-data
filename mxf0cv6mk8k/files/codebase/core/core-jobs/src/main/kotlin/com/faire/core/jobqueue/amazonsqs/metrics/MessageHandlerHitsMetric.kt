package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricResolution
import com.faire.core.proto.observability.MetricUnit

internal object MessageHandlerHitsMetric : LongCounterMetric<MessageHandlerHitsMetric>(
    MetricDefinition(
        name = "faire.message.handler.hits",
        description = "The number of times a message handler was invoked",
        unit = MetricUnit.HIT,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.RESOURCE_NAME,
            Labels.QUEUE_NAME,
            Labels.JOB_NAME,
            Labels.ERROR,
            Labels.ERROR_TYPE,
            Labels.JOB_STATE,
            Labels.QUEUE_PRIORITY,
        ),
        withCanaryRole = CanaryRoleLabel.ENABLED,
        withResolution = MetricResolution.HIGH,
    ),
) {
    enum class ErrorTypeLabel {
        TRANSIENT,
        ERROR,
        BUG,
        UNKNOWN,
    }

    object Labels : MetricLabels<MessageHandlerHitsMetric>() {
        val RESOURCE_NAME = stringLabel("resource_name", "Name of the job queue")
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
        val JOB_NAME = stringLabel("job", "Qualified name of the job's class")
        val ERROR = booleanLabel("error", "Permanent failure or exception-backed failed attempt")
        val ERROR_TYPE = enumLabel<ErrorTypeLabel>("error_type", "Classified type for failed job runs")
        val JOB_STATE = enumLabel<RunState>("job_run.state")
        val QUEUE_PRIORITY = enumLabel<JobPriority>("job_priority", "Specified priority of the queue")
    }
}
