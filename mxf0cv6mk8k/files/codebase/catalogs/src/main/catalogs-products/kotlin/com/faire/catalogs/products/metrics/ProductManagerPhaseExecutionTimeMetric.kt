package com.faire.catalogs.products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/** Tracks coarse ProductManager create/update phase and whole-call latency for dashboard attribution. */
internal object ProductManagerPhaseExecutionTimeMetric : LongDistributionMetric<ProductManagerPhaseExecutionTimeMetric>(
    MetricDefinition(
        name = "faire.catalogs.product_manager.phase_execution_time",
        description = "Execution time for coarse ProductManager create/update phases and whole-call totals.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.PRODUCTS,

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
        RESOLVE_EXISTING_IMAGES,
        VALIDATE_INPUT,
        PRE_TRANSACTION_IMAGES,
        TRANSACTION,
        POST_TRANSACTION_WORK,
        TOTAL,
    }

    object Labels : MetricLabels<ProductManagerPhaseExecutionTimeMetric>() {
        val OPERATION = enumLabel<Operation>("operation")
        val PHASE = enumLabel<Phase>("phase")
    }
}
