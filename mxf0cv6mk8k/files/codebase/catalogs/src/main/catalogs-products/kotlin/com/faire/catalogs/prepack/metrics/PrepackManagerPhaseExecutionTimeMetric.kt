package com.faire.catalogs.prepack.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/** Tracks coarse PrepackManager create/update phase and whole-call latency for contention attribution. */
internal object PrepackManagerPhaseExecutionTimeMetric : LongDistributionMetric<PrepackManagerPhaseExecutionTimeMetric>(
    MetricDefinition(
        name = "faire.catalogs.prepack_manager.phase_execution_time",
        description = "Execution time for coarse PrepackManager create/update phases and whole-call totals.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.PREPACKS,
        labels = listOf(
            Labels.OPERATION,
            Labels.PHASE,
        ),
    ),
) {
    enum class Operation {
        CREATE,
        UPDATE,
    }

    enum class Phase {
        PRE_TRANSACTION_WORK,
        TRANSACTION,
        POST_TRANSACTION_WORK,
        TOTAL,
    }

    object Labels : MetricLabels<PrepackManagerPhaseExecutionTimeMetric>() {
        val OPERATION = enumLabel<Operation>("operation")
        val PHASE = enumLabel<Phase>("phase")
    }
}
