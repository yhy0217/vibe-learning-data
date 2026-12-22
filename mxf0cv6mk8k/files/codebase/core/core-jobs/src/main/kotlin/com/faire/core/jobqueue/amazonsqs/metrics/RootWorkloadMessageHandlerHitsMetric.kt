package com.faire.core.jobqueue.amazonsqs.metrics

import com.faire.core.jobqueue.RunState
import com.faire.core.logging.RootWorkloadAttribution.RootType
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.CanaryRoleLabel
import com.faire.core.proto.observability.MetricResolution
import com.faire.core.proto.observability.MetricUnit
import com.faire.core.proto.observability.VersionLabel

internal object RootWorkloadMessageHandlerHitsMetric : LongCounterMetric<RootWorkloadMessageHandlerHitsMetric>(
    MetricDefinition(
        name = "faire.root_workload.message_handler.hits",
        description = "The number of times a message handler was invoked by an attributed root workload (backfill " +
            "or analytics pipeline), directly or downstream.",
        unit = MetricUnit.HIT,
        productArea = ProductArea.JOBS,
        labels = listOf(
            Labels.QUEUE_NAME,
            Labels.ROOT_TYPE,
            Labels.WORKLOAD,
            Labels.PARENT_OPERATION_TYPE,
            Labels.JOB_STATE,
        ),
        withCanaryRole = CanaryRoleLabel.DISABLED,
        withVersion = VersionLabel.DISABLED,
        withResolution = MetricResolution.LOW,
    ),
) {
    enum class ParentOperationType {
        BACKFILL,
        EVENT_PROCESS,
        MESSAGE_HANDLER,
        HTTP_HANDLER,
        GRPC_HANDLER,
        OTHER,
    }

    object Labels : MetricLabels<RootWorkloadMessageHandlerHitsMetric>() {
        val QUEUE_NAME = stringLabel("queue", "Name of the job queue")
        val ROOT_TYPE = enumLabel<RootType>("root_type", "The kind of workload at the root of the operation")
        val WORKLOAD = stringLabel("workload", "The root workload name, e.g. the backfill class or pipeline task")
        val PARENT_OPERATION_TYPE = enumLabel<ParentOperationType>(
            "parent_operation_type",
            "Bounded operation type of the parent that enqueued this job",
        )
        val JOB_STATE = enumLabel<RunState>("job_state", "Final outcome state of the job run")
    }
}
