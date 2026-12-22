package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object MessageTimeInQueueMetric : LongDistributionMetric<MessageTimeInQueueMetric>(
    MetricDefinition(
        name = "faire.message.time_in_queue_ms",
        description = "The time a message spent in the queue",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.RESOURCE_NAME,
            Labels.QUEUE_NAME,
            Labels.JOB_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<MessageTimeInQueueMetric>() {
        val RESOURCE_NAME = stringLabel("resource_name", "Name of the job queue")
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
        val JOB_NAME = stringLabel("job", "Qualified name of the job's class")
    }
}
