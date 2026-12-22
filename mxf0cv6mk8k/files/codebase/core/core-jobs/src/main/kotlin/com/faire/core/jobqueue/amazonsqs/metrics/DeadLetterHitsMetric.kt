package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object DeadLetterHitsMetric : LongCounterMetric<DeadLetterHitsMetric>(
    MetricDefinition(
        name = "faire.message.handler.dead_letter.hits",
        description = "The number of times a message is dead-lettered.",
        unit = MetricUnit.HIT,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.RESOURCE_NAME,
            Labels.QUEUE_NAME,
            Labels.QUEUE_PRIORITY,
            Labels.JOB_NAME,
            Labels.IDENTIFIER,
        ),
    ),
) {
    object Labels : MetricLabels<DeadLetterHitsMetric>() {
        val RESOURCE_NAME = stringLabel("resource_name", "Name of the job queue")
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
        val JOB_NAME = stringLabel("job", "Qualified name of the job's class")
        val QUEUE_PRIORITY = enumLabel<JobPriority>("job_priority", "Specified priority of the queue")
        val IDENTIFIER = stringLabel("identifier", "Identifier for this specific job")
    }
}
