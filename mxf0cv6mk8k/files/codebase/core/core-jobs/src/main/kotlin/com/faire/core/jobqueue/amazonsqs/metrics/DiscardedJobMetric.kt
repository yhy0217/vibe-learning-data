package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object DiscardedJobMetric : LongCounterMetric<DiscardedJobMetric>(
    MetricDefinition(
        name = "faire.jobs.discarded",
        description = "Number of jobs discarded by the job queue",
        unit = MetricUnit.JOB,
        productArea = ProductArea.JOBS,
        labels = listOf(Labels.DISCARD_POLICY, Labels.QUEUE),
    ),
) {
    object Labels : MetricLabels<DiscardedJobMetric>() {
        val DISCARD_POLICY = classNameLabel("discard_policy_type")
        val QUEUE = stringLabel("queue")
    }
}
