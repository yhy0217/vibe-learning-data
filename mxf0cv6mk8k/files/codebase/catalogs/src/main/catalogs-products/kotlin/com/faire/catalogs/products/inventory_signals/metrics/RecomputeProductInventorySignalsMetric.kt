package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counter for invocations of `RecomputeProductInventorySignalsJobHandler.handle`. Tagged
 * `skip_if_unchanged:{true,false}` so the skip-rate (rollup result equal to existing row) can be tracked
 * in production. A high skip rate means the dedup + skip-if-unchanged combination is doing its job.
 */
internal object RecomputeProductInventorySignalsMetric : LongCounterMetric<RecomputeProductInventorySignalsMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory_signals.product.handle",
        description = "Counter for product-level inventory signal recomputations, tagged by whether the rollup " +
            "result matched the existing row (skip_if_unchanged=true) or required a write (false).",
        unit = MetricUnit.JOB,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.SKIP_IF_UNCHANGED),
    ),
) {
    fun record(skipIfUnchanged: Boolean) {
        increment(Labels.SKIP_IF_UNCHANGED withValue skipIfUnchanged)
    }

    object Labels : MetricLabels<RecomputeProductInventorySignalsMetric>() {
        val SKIP_IF_UNCHANGED = booleanLabel(
            name = "skip_if_unchanged",
            description = "True if the recomputed (inventoryStatus, isSellingFast) equaled the existing row and " +
                "no DB write was issued; false if a save/update occurred.",
        )
    }
}
