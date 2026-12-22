package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object JobMessageSizeMetric : LongDistributionMetric<JobMessageSizeMetric>(
    MetricDefinition(
        name = "faire.job.message.size",
        description = "Distribution of the size of job messages",
        unit = MetricUnit.BYTE,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.QUEUE_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<JobMessageSizeMetric>() {
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
    }
}
