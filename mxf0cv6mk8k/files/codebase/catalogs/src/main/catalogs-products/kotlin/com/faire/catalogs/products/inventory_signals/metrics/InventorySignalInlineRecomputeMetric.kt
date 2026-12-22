package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/** Tracks inline inventory-signal recompute attempts by gate outcome. */
internal object InventorySignalInlineRecomputeMetric :
    LongCounterMetric<InventorySignalInlineRecomputeMetric>(
        MetricDefinition(
            name = "faire.catalogs.inventory_signals.inline_recompute.outcome",
            description = "Inline inventory-signal recompute attempts tagged by gate outcome.",
            unit = MetricUnit.JOB,
            productArea = ProductArea.INVENTORY,
            labels = listOf(Labels.OUTCOME),
        ),
    ) {
    fun record(outcome: Outcome) {
        increment(Labels.OUTCOME withValue outcome)
    }

    enum class Outcome {
        APPLIED,
        FAILED,
        SKIPPED_SOURCE,
        SKIPPED_BULK,
        SKIPPED_EMPTY,
        SKIPPED_DEADLINE,
    }

    object Labels : MetricLabels<InventorySignalInlineRecomputeMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }
}
