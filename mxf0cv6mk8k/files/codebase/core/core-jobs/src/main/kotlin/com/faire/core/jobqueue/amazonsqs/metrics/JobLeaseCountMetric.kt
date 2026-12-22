package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongGaugeMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object JobLeaseCountMetric : LongGaugeMetric<JobLeaseCountMetric>(
    MetricDefinition(
        name = "faire.jobs.lease.count",
        description = "Measures desired number of job leases / parallel threads for a queue, total across all workers",
        unit = MetricUnit.THREAD,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.QUEUE_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<JobLeaseCountMetric>() {
        val QUEUE_NAME = stringLabel(
            name = "queue",
            description = "name of the job queue",
        )
    }
}
