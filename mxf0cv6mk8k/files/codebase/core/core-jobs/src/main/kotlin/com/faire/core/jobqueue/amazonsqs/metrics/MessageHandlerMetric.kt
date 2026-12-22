package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.DoubleDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object MessageHandlerMetric : DoubleDistributionMetric<MessageHandlerMetric>(
    MetricDefinition(
        name = "faire.message.handler",
        description = "The duration of the message handler execution",
        unit = MetricUnit.SECOND,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.RESOURCE_NAME,
            Labels.QUEUE_NAME,
            Labels.JOB_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<MessageHandlerMetric>() {
        val RESOURCE_NAME = stringLabel("resource_name", "Name of the job queue")
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
        val JOB_NAME = stringLabel("job", "Qualified name of the job's class")
    }
}
