package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.data.CartItemIssue

internal object AutoResolutionAppliedMetric : LongCounterMetric<AutoResolutionAppliedMetric>(
    MetricDefinition(
        name = "faire.carts.auto_resolution_applied",
        description = """
            Counts cart item issue auto-resolutions that were applied and committed, one per resolution record. SYNC
            resolutions run inline on cart fetches; ASYNC resolutions run in the auto-resolution job.
        """.trimIndent(),
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.PATH,
            Labels.REASON,
        ),
    ),
) {
    enum class Path {
        SYNC,
        ASYNC,
    }

    object Labels : MetricLabels<AutoResolutionAppliedMetric>() {
        val PATH = enumLabel<Path>("path")
        val REASON = enumLabel<CartItemIssue.Reason>("reason")
    }

    fun record(path: Path, reasons: Collection<CartItemIssue.Reason>) {
        for ((reason, count) in reasons.groupingBy { it }.eachCount()) {
            record(
                count.toLong(),
                Labels.PATH withValue path,
                Labels.REASON withValue reason,
            )
        }
    }
}
