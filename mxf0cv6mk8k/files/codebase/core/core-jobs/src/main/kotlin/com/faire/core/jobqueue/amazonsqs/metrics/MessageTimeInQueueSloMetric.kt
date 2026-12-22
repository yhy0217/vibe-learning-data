package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.DoubleGaugeMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object MessageTimeInQueueSloMetric : DoubleGaugeMetric<MessageTimeInQueueSloMetric>(
    MetricDefinition(
        name = "faire.message.time_in_queue_ms.slo",
        description = "The SLO for the time a message spent in the queue",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.RESOURCE_NAME,
            Labels.QUEUE_NAME,
            Labels.JOB_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<MessageTimeInQueueSloMetric>() {
        val RESOURCE_NAME = stringLabel("resource_name", "Name of the job queue")
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
        val JOB_NAME = stringLabel("job", "Qualified name of the job's class")
    }
}
