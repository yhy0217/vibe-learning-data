package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object RecomputeOptionInventorySignalsMetric : LongCounterMetric<RecomputeOptionInventorySignalsMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory_signals.option.handle",
        description = "Counter for option-level inventory signal recomputations, tagged by whether the recomputed " +
            "result matched the existing row (skip_if_unchanged=true) or required a write (false).",
        unit = MetricUnit.JOB,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.SKIP_IF_UNCHANGED),
    ),
) {
    fun record(skipIfUnchanged: Boolean) {
        increment(Labels.SKIP_IF_UNCHANGED withValue skipIfUnchanged)
    }

    object Labels : MetricLabels<RecomputeOptionInventorySignalsMetric>() {
        val SKIP_IF_UNCHANGED = booleanLabel(
            name = "skip_if_unchanged",
            description = "True if the recomputed (inventoryStatus, isSellingFast) equaled the existing row and " +
                "no DB write was issued; false if a save/update occurred.",
        )
    }
}
