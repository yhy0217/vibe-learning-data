package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ImmediateConsumeJobDurationMetric : LongDistributionMetric<ImmediateConsumeJobDurationMetric>(
    MetricDefinition(
        name = "faire.immediate_consume_job_publisher.job_duration",
        description = "Measures how long a job takes to complete",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.JOBS,

        labels = listOf(
            Labels.JOB_NAME,
        ),
    ),
) {
    object Labels : MetricLabels<ImmediateConsumeJobDurationMetric>() {
        val JOB_NAME = classNameLabel(
            name = "job_name",
            description = "name of the job",
        )
    }
}
