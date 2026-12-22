package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ImmediateConsumeJobExecutionDelayMetric :
    LongDistributionMetric<ImmediateConsumeJobExecutionDelayMetric>(
        MetricDefinition(
            name = "faire.immediate_consume_job_publisher.job_execution_delay",
            description = "Measures the delay between a job's scheduling and its actual execution",
            unit = MetricUnit.SECOND,
            productArea = ProductArea.JOBS,
            labels = listOf(
                Labels.JOB_NAME,
                Labels.JOB_PRIORITY,
            ),
        ),
    ) {
    object Labels : MetricLabels<ImmediateConsumeJobExecutionDelayMetric>() {
        val JOB_NAME = classNameLabel(
            name = "job_name",
            description = "name of the job",
        )
        val JOB_PRIORITY = enumLabel<JobPriority>(
            name = "job_priority",
            description = "priority of the job",
        )
    }
}
