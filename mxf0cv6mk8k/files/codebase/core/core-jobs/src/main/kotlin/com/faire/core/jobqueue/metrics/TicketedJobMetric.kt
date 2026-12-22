package com.faire.core.jobqueue.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object TicketedJobMetric : LongCounterMetric<TicketedJobMetric>(
    MetricDefinition(
        name = "faire.ticketed_job",
        description = "The number of ticketed jobs per queue",
        unit = MetricUnit.JOB,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.QUEUE_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<TicketedJobMetric>() {
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
    }
}
