package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object JobTimeoutHitsMetric : LongCounterMetric<JobTimeoutHitsMetric>(
    MetricDefinition(
        name = "faire.job.timeout.hits",
        description = "The number of times a job execution timed out.",
        unit = MetricUnit.HIT,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.QUEUE_NAME,
            Labels.JOB_NAME,
            Labels.QUEUE_PRIORITY,
        ),
    ),
) {
    object Labels : MetricLabels<JobTimeoutHitsMetric>() {
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
        val JOB_NAME = stringLabel("job", "Qualified name of the job's class")
        val QUEUE_PRIORITY = enumLabel<JobPriority>("job_priority", "Specified priority of the queue")
    }
}
